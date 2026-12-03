# Cognito auth engine: structural reference branch

This branch shows what the planned separation of the Cognito auth logic from the Auth plugin looks like in code. It is a reference for reviewing the design, not a branch to merge. Some steps are complete, some are illustrated on a small part of the code, and some are not done; the lists below say which.

The plan moves the auth logic out of `aws-auth-cognito` (the plugin) into a new module, `aws-auth-cognito-engine` (the engine), that does not depend on Amplify core. The plugin keeps its public API and becomes a thin layer that converts between Amplify types and engine types and publishes Hub events. A standalone Cognito client can then reuse the engine.

The branch starts at `a4a56652` on `main`.

## Commits

Each commit is one planned PR, in the planned order. PR numbers are those of the plan. PRs 1, 2, 5, 8b, 8c and 11 have no commit here.

| Commit | PR | What it does | Compiles |
|---|---|---|---|
| `refactor(auth): add aws-auth-cognito-engine module` | 6 | Empty engine module modelled on `aws-kinesis`, POM marked internal, `settings.gradle.kts` include, plugin `api(project(":aws-auth-cognito-engine"))` with a `strictly` constraint at the shared version, empty engine `.api` | Yes |
| `refactor(auth): move state machine framework and credential data types to the engine` | 7 | Moves 27 files (`statemachine/` framework, the Amplify-free `codegen/data` types, `CredentialStoreError`, `MaskUtil`), `internal` to public `@InternalAmplifyApi`. Adds `EngineException.Unknown` for the JWT parse errors in `Tokens.kt` and its `toAuthException` branch. Fixes the smart casts that no longer work across the module boundary | Yes |
| `fix(auth): replace the credential store state machine with a per-key locked client` | 3, 4 | New `CredentialStoreClient`: one reference-counted `Mutex` per repository key, legacy migration once per process per pool namespace, every failure surfaced as `CredentialStoreError`. Deletes the store state machine, its events, states and actions. `StateMachine` runs on `Dispatchers.Default.limitedParallelism(1)` and gains `close()` | Yes |
| `refactor(auth): add EngineException hierarchy and EngineBridge` | 8a | The full sealed `EngineException` and `EngineBridge.toAuthException`, which maps each case to the Amplify exception it replaces with the same message. `toAuthException` gains one `EngineException` branch. Adds `scripts/cognito-engine/rename_table.json` | Yes |
| `refactor(auth): move auth state machine, actions and helpers to the engine` | 9 | Moves `actions/`, `asf/`, `data/`, 16 helpers, states, events, errors, `AuthEnvironment`, `AuthStateMachine`, `CredentialStoreClient`, `HostedUIClient` and `CognitoExtensions` (109 files). Adds `EngineConfiguration`, `EngineAuthFlowType`, `EngineWebUIPrompt` and `CognitoServiceClients` (SDK client construction). `HostedUIClient` takes an intent factory for `CustomTabsManagerActivity` | Yes |
| `refactor(auth): add CognitoAuthEngine with signIn and fetchAuthSession` | 10 | `CognitoAuthEngine` with `signIn` and `fetchAuthSession`. `SignInUseCase` and `FetchAuthSessionUseCase` reduced to type mapping and Hub | Yes |
| `docs: add engine structure notes` | | This file | Yes |
| `refactor(auth): move EngineBridge to its own plugin package` | 8a | Moves `EngineBridge` from `auth.cognito.engine` to `auth.cognito.bridge`, so the engine package is not split between the modules | Yes |

## Module layout at the last commit

| Module | Contents |
|---|---|
| `aws-auth-cognito-engine` | 142 Kotlin files. Packages `com.amplifyframework.statemachine.**`, `com.amplifyframework.auth.cognito.actions`, `.asf`, `.data`, `.engine`, `.engine.helpers`, `.engine.util` |
| `aws-auth-cognito` | Plugin class, use cases, public options, results, exceptions, activities, `AuthConfiguration`, `AWSCognitoAuthService`, `EngineBridge` (in `auth.cognito.bridge`), `FlutterFactory`, `AuthLogger`, `HostedUIOptionsMapper`, `StateMachineExtensions` |

Engine-bound files from the plugin's root, `helpers` and `util` packages moved to `auth.cognito.engine`, `auth.cognito.engine.helpers` and `auth.cognito.engine.util`. Files in `actions`, `asf`, `data` and `statemachine` kept their packages.

## What is complete, illustrative or not done

### Complete for the code it covers

- The engine module, its publishing fields and the `strictly` constraint (PR 6). The constraint is declared on the published coordinates, because Gradle does not allow a version constraint on a project dependency. The version-resolution check with an external consumer is not done.
- The framework and data-type move (PR 7), and the PR 9 move. Every moved file compiles in the engine; the plugin's public API file is unchanged.
- The credential store client (PR 3) and the dispatcher change (PR 4), as far as `CredentialStoreClient` and `StateMachine` go.
- `EngineException` and `EngineBridge` (PR 8a), with a test per group of cases.

### Illustrative

- **PR 8a sites.** Only the plugin-owned exceptions that engine code threw (`InvalidUserPoolConfigurationException`, `InvalidOauthConfigurationException`, `CodeValidationException`, `ParseTokenException`, `InvalidGrantException`, `InvalidParameterException`, `UserCancelledException`, the four WebAuthn exceptions) are replaced by `EngineException` cases, because the engine cannot see plugin types. The core auth exceptions (`ServiceException`, `InvalidStateException`, `SignedOutException` and others) are still thrown by engine code. Each such import is tagged `// PR 8a: replaced by EngineException.Xxx`.
- **PR 8b and 8c.** Engine files still import core value types (`AuthFactorType`, `MFAType`, `AuthUserAttribute`, `AuthProvider`, sign-in and sign-up results), core `Logger` and `AmplifyException`. Each import is tagged `// PR 8b: replaced by EngineXxx` or `// PR 8c: ...`; 66 imports carry a tag. The two plugin-owned value types the engine used, `AuthFlowType` and `AuthWebUIPrompt`, and the plugin's `AuthConfiguration`, are replaced here because the move needed it.
- **PR 10.** Only `signIn` and `fetchAuthSession` are engine functions. The other 30 use cases still drive the state machine themselves. `CognitoAuthEngine` is built inside `AuthUseCaseFactory`; it does not yet own the state machine, the environment or `close()`. Declarations are still public `@InternalAmplifyApi`; nothing has returned to `internal`.

### Engine dependencies that the plan does not allow yet

`aws-auth-cognito-engine/build.gradle.kts` declares `api(project(":core"))` and `implementation(project(":aws-core"))`. They stay until PR 8b and 8c replace the core types above and PR 5 moves `setHttpEngine` (used by `CognitoServiceClients`) to `foundation-bridge`. With them, gate G8 (no core dependency) would fail.

### Not done

- PR 1 (golden fixtures and CI gates G2 to G11), PR 2 (tests that reproduce the store bugs, thread-count test), PR 5, PR 11.
- From PR 3: the feature tests still use a mocked store client, not the real one; `loadOrCreateAsfDevice()` and `storeDeviceMetadataIfAbsent()` exist on the client but `AuthEnvironment` does not call them yet; the two configure actions do not send `ConfigurationFailed`; the new instrumentation test is not written. The existing instrumentation test is renamed `CredentialStoreMigrationInstrumentationTest`.
- From PR 4: actions still launch in `GlobalScope` (`ConcurrentEffectExecutor`); nothing calls `StateMachine.close()`; Custom Tabs is not unbound; the three blocking calls have not moved to `Dispatchers.IO`.
- The run-time version check (`CognitoAuthEngine.libraryVersion()`), the logger factory and `InternalApiConsumerTest`.

### Differences from the plan, for review

- **`EngineBridge` lives in the plugin package `auth.cognito.bridge`,** not `auth.cognito.engine`, so that the engine package is not split between the two modules. The only package in both modules is `statemachine.codegen.data`, which holds the three configuration classes the plugin keeps.
- **Additions not in the plan's tables:** `EngineException.AlreadySignedIn` (sign-in's `SignedInException`), `CognitoAuthEngine.PriorStateError` (keeps sign-in's "Sign in failed." fallback message when the state machine is already in an error state), `EngineSession.isCredentialError` (keeps the `InvalidAccountTypeException` wrap for authorization errors), `CognitoServiceClients` (the engine-side SDK clients that the public `AWSCognitoAuthService` now wraps), and `KeyedMutex`.
- `AmplifyCredential.isValid()` moved to the engine (`CredentialValidity.kt`), so tests that stub it now name `com.amplifyframework.auth.cognito.engine.CredentialValidityKt`.
- The engine `.api` file is 3,686 lines at the last commit, because every moved declaration is public while the move is in progress. Top-level `@InternalAmplifyApi` declarations are already excluded; the file lists nested classes, companions and generated serializers.

## Tests

`./gradlew :aws-auth-cognito:testDebugUnitTest` at the last commit: 567 tests, 0 failures, 3 skipped. The skipped tests are the three `JsonGenerator` tasks, which are skipped on `main` too.

Tests were changed where a type moved or was replaced, without changing what they check:

- Imports updated for the renamed packages.
- Action, credential store and environment tests mock `EngineConfiguration`, `EngineUserPoolConfiguration` and `CognitoServiceClients` instead of the plugin types.
- `CredentialStoreClientTest` is rewritten for the new client (5 tests: per-call results, one migration per namespace, error wrapping, store-if-absent, independent keys and an empty lock map).
- `WebAuthnHelperTest`, `SignOutUseCaseTest` and `HostedUIHelperTest` check the engine case and its mapped Amplify exception or enum.
- `AWSCognitoAuthPluginTest.verifyEscapeHatch` checks that the escape hatch exposes the engine's SDK clients.
- New: `EngineBridgeTest` (5 tests).

`:aws-auth-cognito:compileDebugAndroidTestKotlin` fails on this branch and on `main` alike, because the instrumentation tests read configuration files that are not in the repository.

## Building

```bash
./gradlew :aws-auth-cognito-engine:assembleDebug :aws-auth-cognito:assembleDebug
./gradlew :aws-auth-cognito:apiCheck :aws-auth-cognito-engine:apiCheck
./gradlew :aws-auth-cognito:testDebugUnitTest
```

To step through the plan, check out each commit in order; each one compiles.
