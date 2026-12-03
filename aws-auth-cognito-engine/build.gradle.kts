/*
 * Copyright 2026 Amazon.com, Inc. or its affiliates. All Rights Reserved.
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

plugins {
    alias(libs.plugins.amplify.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.amplify.publishing)
}

apply(from = rootProject.file("configuration/checkstyle.gradle"))

android {
    namespace = "com.amplifyframework.auth.cognito.engine"
}

// The engine must not depend on :core-kotlin, :aws-auth-plugins-core or :aws-auth-cognito, and after PRs 5, 8b and
// 8c not on :core or :aws-core either.
dependencies {
    api(project(":annotations"))
    api(project(":foundation"))
    api(project(":foundation-bridge"))

    // Temporary. Engine code still uses core auth types, core logging and AmplifyException until PRs 8b and 8c
    // replace them, and setHttpEngine from aws-core until PR 5 moves it to foundation-bridge.
    api(project(":core"))
    implementation(project(":aws-core"))

    implementation(libs.kotlin.coroutines)
    implementation(libs.kotlin.serializationJson)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.security)
    implementation(libs.androidx.credentials)

    api(platform(libs.aws.bom))
    implementation(libs.aws.http)
    api(libs.aws.cognitoidentity)
    api(libs.aws.cognitoidentityprovider)

    testImplementation(libs.bundles.test.unit)
    testImplementation(libs.bundles.test.unit.android)
    testImplementation(project(":testutils"))
}
