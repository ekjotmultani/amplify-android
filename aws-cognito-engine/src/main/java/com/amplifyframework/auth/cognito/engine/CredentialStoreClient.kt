/*
 * Copyright 2022 Amazon.com, Inc. or its affiliates. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 * You may not use this file except in compliance with the License.
 * A copy of the License is located at
 *
 *  http://aws.amazon.com/apache2.0
 *
 * or in the "license" file accompanying this file. This file is distributed
 * on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */

package com.amplifyframework.auth.cognito.engine

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.amplifyframework.annotations.InternalAmplifyApi
import com.amplifyframework.auth.cognito.data.AWSCognitoAuthCredentialStore
import com.amplifyframework.auth.cognito.data.AWSCognitoLegacyCredentialStore
import com.amplifyframework.logging.Logger // PR 8c: replaced by the foundation Logger
import com.amplifyframework.statemachine.codegen.data.AmplifyCredential
import com.amplifyframework.statemachine.codegen.data.CredentialType
import com.amplifyframework.statemachine.codegen.data.DeviceMetadata
import com.amplifyframework.statemachine.codegen.errors.CredentialStoreError
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@InternalAmplifyApi
interface StoreClientBehavior {
    suspend fun loadCredentials(credentialType: CredentialType): AmplifyCredential
    suspend fun storeCredentials(credentialType: CredentialType, amplifyCredential: AmplifyCredential)
    suspend fun clearCredentials(credentialType: CredentialType)
}

/**
 * Reads and writes saved credentials.
 *
 * Each call locks the repository key it touches, so callers that use different keys never wait on each other and
 * callers that use the same key are served one at a time, in arrival order. Before the first call of any kind for a
 * pool namespace, the credentials left by the older AWS mobile SDK are migrated, once per process.
 *
 * Every failure reaches the caller that made the call as a [CredentialStoreError].
 */
@InternalAmplifyApi
class CredentialStoreClient @VisibleForTesting constructor(
    private val credentialStore: AWSCognitoAuthCredentialStore,
    private val legacyCredentialStore: AWSCognitoLegacyCredentialStore,
    val logger: Logger,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : StoreClientBehavior {

    constructor(configuration: EngineConfiguration, context: Context, logger: Logger) : this(
        credentialStore = AWSCognitoAuthCredentialStore(context.applicationContext, configuration),
        legacyCredentialStore = AWSCognitoLegacyCredentialStore(context.applicationContext, configuration),
        logger = logger
    )

    private val namespace = credentialStore.namespace

    override suspend fun loadCredentials(credentialType: CredentialType): AmplifyCredential =
        locked(lockKey(credentialType)) {
            when (credentialType) {
                CredentialType.Amplify -> credentialStore.retrieveCredential()
                is CredentialType.Device ->
                    AmplifyCredential.DeviceData(credentialStore.retrieveDeviceMetadata(credentialType.username))
                CredentialType.ASF -> credentialStore.retrieveASFDevice()
            }
        }

    override suspend fun storeCredentials(credentialType: CredentialType, amplifyCredential: AmplifyCredential) =
        locked(lockKey(credentialType)) {
            when (credentialType) {
                CredentialType.Amplify -> credentialStore.saveCredential(amplifyCredential)
                is CredentialType.Device -> (amplifyCredential as? AmplifyCredential.DeviceMetaDataTypeCredential)
                    ?.let { credentialStore.saveDeviceMetadata(credentialType.username, it.deviceMetadata) }
                CredentialType.ASF -> (amplifyCredential as? AmplifyCredential.ASFDevice)
                    ?.takeIf { it.id != null }
                    ?.let { credentialStore.saveASFDevice(it) }
            }
            Unit
        }

    override suspend fun clearCredentials(credentialType: CredentialType) = locked(lockKey(credentialType)) {
        when (credentialType) {
            CredentialType.Amplify -> credentialStore.deleteCredential()
            is CredentialType.Device -> credentialStore.deleteDeviceKeyCredential(credentialType.username)
            CredentialType.ASF -> credentialStore.deleteASFDevice()
        }
    }

    /**
     * Returns the stored ASF device id, creating and saving one first if there is none. The read and the write are
     * one locked operation, so two callers never create two ids.
     */
    suspend fun loadOrCreateAsfDevice(): String = locked(lockKey(CredentialType.ASF)) {
        credentialStore.retrieveASFDevice().id ?: "${UUID.randomUUID()}:${Date().time}".also {
            credentialStore.saveASFDevice(AmplifyCredential.ASFDevice(it))
        }
    }

    /**
     * Saves [metadata] for [username] unless that user already has device metadata. Returns true if it was saved.
     */
    suspend fun storeDeviceMetadataIfAbsent(username: String, metadata: DeviceMetadata.Metadata): Boolean =
        locked(lockKey(CredentialType.Device(username))) {
            if (credentialStore.retrieveDeviceMetadata(username) == DeviceMetadata.Empty) {
                credentialStore.saveDeviceMetadata(username, metadata)
                true
            } else {
                false
            }
        }

    private fun lockKey(credentialType: CredentialType) = when (credentialType) {
        CredentialType.Amplify -> "$namespace.$KEY_SESSION"
        is CredentialType.Device -> "$namespace.${credentialType.username}.$KEY_DEVICE_METADATA"
        CredentialType.ASF -> "$namespace.$KEY_ASF_DEVICE"
    }

    // The block is not suspending, so it cannot call back into this client while holding a lock. The only
    // suspension under the lock is the switch to the IO dispatcher.
    private suspend fun <T> locked(key: String, block: () -> T): T {
        ensureMigrated()
        return keyLocks.withLock(key) { runOnIo(block) }
    }

    private suspend fun ensureMigrated() {
        if (namespace in migratedNamespaces) return
        keyLocks.withLock("$namespace.$MIGRATION_LOCK") {
            if (namespace !in migratedNamespaces) {
                // A failed migration is not retried in this process; it runs again at the next process start.
                try {
                    runOnIo(::migrateLegacyStore)
                } finally {
                    migratedNamespaces += namespace
                }
            }
        }
    }

    private suspend fun <T> runOnIo(block: () -> T): T = withContext(ioDispatcher) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: CredentialStoreError) {
            throw e
        } catch (e: Exception) {
            throw CredentialStoreError(e.message ?: "Credential store operation failed", e)
        }
    }

    // Same order as before this client replaced the credential store state machine.
    private fun migrateLegacyStore() {
        val credentials = legacyCredentialStore.retrieveCredential()
        if (credentials != AmplifyCredential.Empty) {
            credentialStore.saveCredential(credentials)
            legacyCredentialStore.deleteCredential()
        }

        // Device metadata already in the current store is newer than the legacy copy, so it is not replaced.
        legacyCredentialStore.retrieveDeviceMetadataUsernameList().forEach { username ->
            val deviceMetaData = legacyCredentialStore.retrieveDeviceMetadata(username)
            if (deviceMetaData != DeviceMetadata.Empty) {
                if (credentialStore.retrieveDeviceMetadata(username) == DeviceMetadata.Empty) {
                    credentialStore.saveDeviceMetadata(username, deviceMetaData)
                }
                legacyCredentialStore.deleteDeviceKeyCredential(username)
            }
        }

        val asfDevice = legacyCredentialStore.retrieveASFDevice()
        asfDevice.id?.let {
            credentialStore.saveASFDevice(asfDevice)
            legacyCredentialStore.deleteASFDevice()
        }
    }

    companion object {
        private const val KEY_SESSION = "session"
        private const val KEY_DEVICE_METADATA = "deviceMetadata"
        private const val KEY_ASF_DEVICE = "asfDevice"
        private const val MIGRATION_LOCK = "legacyMigration"

        // Process-wide, so every client for the same pool namespace shares the same locks.
        @VisibleForTesting
        val keyLocks = KeyedMutex()

        private val migratedNamespaces: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}

/**
 * One [Mutex] per key. Entries are reference counted under the map's monitor: incremented before waiting and
 * decremented after unlocking, and removed at zero. An entry with a holder or a waiter is never removed, so a key
 * never has two locks.
 */
@InternalAmplifyApi
class KeyedMutex {
    private class Entry {
        val mutex = Mutex()
        var users = 0
    }

    private val entries = HashMap<String, Entry>()

    suspend fun <T> withLock(key: String, block: suspend () -> T): T {
        val entry = synchronized(entries) {
            entries.getOrPut(key) { Entry() }.also { it.users++ }
        }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) {
                entry.users--
                if (entry.users == 0) entries.remove(key)
            }
        }
    }

    @VisibleForTesting
    val size: Int
        get() = synchronized(entries) { entries.size }
}
