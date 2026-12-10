# Cognito auth engine: structural reference branch

This branch shows what the planned separation of the Cognito auth logic from the Auth plugin looks like in code. It is a reference for reviewing the design, not a branch to merge. Some steps are complete, some are illustrated on a small part of the code, and some are not done; the lists below say which.

The plan moves the auth logic out of `aws-auth-cognito` (the plugin) into a new module, `aws-cognito-engine` (the engine), that does not depend on Amplify core. The plugin keeps its public API and becomes a thin layer that converts between Amplify types and engine types and publishes Hub events. A standalone Cognito client can then reuse the engine.

The branch starts at `a4a56652` on `main`.

## Commits

Each commit belongs to one planned PR. PR numbers are those of the plan. The first eight commits follow the plan's order; the later ones apply review decisions on top and name the PR they belong to. PRs 1, 2, 5, 8b and 11 have no commit here.

| Commit | PR | What it does | Compiles |
|---|---|---|---|
| `refactor(auth): add aws-auth-cognito-engine module` | 6 | Empty engine module modelled on `aws-kinesis`, POM marked internal, `settings.gradle.kts` include, plugin dependency on the engine with a `strictly` constraint at the shared version, empty engine `.api`. The module had its earlier name here | Yes |
| `refactor(auth): move state machine framework and credential data types to the engine` | 7 | Moves 27 files (`statemachine/` framework, the Amplify-free `codegen/data` types, `CredentialStoreError`, `MaskUtil`), `internal` to public `@InternalAmplifyApi`. Adds `EngineException.Unknown` for the JWT parse errors in `Tokens.kt` and its `toAuthException` branch. Fixes the smart casts that no longer work across the module boundary | Yes |
| `fix(auth): replace the credential store state machine with a per-key locked client` | 3, 4 | New `CredentialStoreClient`: one reference-counted `Mutex` per repository key, legacy migration once per process per pool namespace, every failure surfaced as `CredentialStoreError`. Deletes the store state machine, its events, states and actions. `StateMachine` runs on `Dispatchers.Default.limitedParallelism(1)` and gains `close()`; a later commit replaces the dispatcher | Yes |
| `refactor(auth): add EngineException hierarchy and EngineBridge` | 8a | The full sealed `EngineException` and `EngineBridge.toAuthException`, which maps each case to the Amplify exception it replaces with the same message. `toAuthException` gains one `EngineException` branch. Adds `scripts/cognito-engine/rename_table.json` | Yes |
| `refactor(auth): move auth state machine, actions and helpers to the engine` | 9 | Moves `actions/`, `asf/`, `data/`, 16 helpers, states, events, errors, `AuthEnvironment`, `AuthStateMachine`, `CredentialStoreClient`, `HostedUIClient` and `CognitoExtensions` (109 files). Adds `EngineConfiguration`, `EngineAuthFlowType`, `EngineWebUIPrompt` and `CognitoServiceClients` (SDK client construction). `HostedUIClient` takes an intent factory for `CustomTabsManagerActivity` | Yes |
| `refactor(auth): add CognitoAuthEngine with signIn and fetchAuthSession` | 10 | First version of `CognitoAuthEngine`, with `signIn` and `fetchAuthSession` as functions. Later commits replace the functions with use case classes | Yes |
| `docs: add engine structure notes` | | This file | Yes |
| `refactor(auth): move EngineBridge to its own plugin package` | 8a | Moves `EngineBridge` from `auth.cognito.engine` to `auth.cognito.bridge`, so the engine package is not split between the modules | Yes |
| `refactor(auth): rename the engine module to aws-cognito-engine` | 6 | Renames the module directory, Gradle project, POM artifact id, `.api` file and references | Yes |
| `refactor(auth): depend on the engine with implementation instead of api` | 6 | The plugin declares `implementation(project(":aws-cognito-engine"))`, and the `strictly` constraint moves to `implementation` too. No public or `@InternalAmplifyApi` plugin signature names an engine type, so apps and the Authenticator do not see engine classes at compile time. The plugin's `.api` file is unchanged | Yes |
| `fix(auth): process state machine events with one consumer per machine` | 4 | Replaces `limitedParallelism(1)` with `EventConsumer`: one coroutine per machine on `Dispatchers.Default` reads an unlimited `Channel`, so events are handled one at a time, in the order sent, even if handling suspends. `send` is `trySend`. `close()` closes the channel and cancels the machine's scope. Actions launch in that scope instead of `GlobalScope` | Yes |
| `fix(auth): read the state machine's state through its event queue` | 4 | `getCurrentState()` sends a read message through the same channel and waits for the consumer to answer it, so a read sees every event sent before it, as on the single thread before. A read queued at `close()` returns the last state | Yes |
| `refactor(auth): pass one foundation logger to the engine` | 8c | `AuthEnvironment`, `CredentialStoreClient` and `HostedUIClient` take `foundation`'s `Logger`. The plugin passes `EngineLogger`, which forwards to its `authLogger()`. `WebAuthnHelper`, `AssociateWebAuthnCredentialUseCase` and `WebUiSignInResponseUseCase` log through that logger instead of creating their own | Yes |
| `refactor(auth): move the use cases with no Amplify types, and the use case factory, to the engine` | 10a | `CognitoAuthEngine` becomes the use case factory plus `configure()` and `close()`. `UpdatePasswordUseCase` and `RememberDeviceUseCase` move unchanged, with their tests, to `auth.cognito.engine.usecases`; the plugin calls them directly. They compose the engine `FetchAuthSessionUseCase`, which this commit adds from the earlier engine function. The plugin closes the previous engine on re-configure | Yes |
| `refactor(auth): add the engine SignInUseCase with engine options and an explicit in-progress policy` | 10c | Engine `SignInUseCase` with `EngineSignInOptions` and `SignInInProgressPolicy` (default `CancelInProgress`, today's behaviour). The plugin `SignInUseCase` and `FetchAuthSessionUseCase` keep their names and only convert options in, results and errors out, and publish Hub events. New mapping tests for both | Yes |
| `test(auth): compare the aws-core and kotlinx JSON serializers used for WebAuthn` | 10d | Adds the engine's kotlinx replacement for `Document.toJsonString` and `JsonDocument`, and a test that runs both on a value containing a quote and a backslash | Yes |

## Module layout at the last commit

| Module | Contents |
|---|---|
| `aws-cognito-engine` | 149 Kotlin files. Packages `com.amplifyframework.statemachine.**`, `com.amplifyframework.auth.cognito.actions`, `.asf`, `.data`, `.engine`, `.engine.helpers`, `.engine.usecases`, `.engine.util`. 5 test files |
| `aws-auth-cognito` | Plugin class, 29 use cases and the plugin `AuthUseCaseFactory`, public options, results, exceptions, activities, `AuthConfiguration`, `AWSCognitoAuthService`, `EngineBridge` and `EngineLogger` (in `auth.cognito.bridge`), `FlutterFactory`, `AuthLogger`, `HostedUIOptionsMapper`, `StateMachineExtensions` |

Engine-bound files from the plugin's root, `helpers` and `util` packages moved to `auth.cognito.engine`, `auth.cognito.engine.helpers` and `auth.cognito.engine.util`. Files in `actions`, `asf`, `data` and `statemachine` kept their packages. Engine use cases are in `auth.cognito.engine.usecases`; the plugin classes that wrap them keep their names in `auth.cognito.usecases`.

## What is complete, illustrative or not done

### Complete for the code it covers

- The engine module, its publishing fields, the `implementation` dependency and the `strictly` constraint (PR 6). The constraint is declared on the published coordinates, because Gradle does not allow a version constraint on a project dependency. The version-resolution check with an external consumer is not done.
- The framework and data-type move (PR 7), and the PR 9 move. Every moved file compiles in the engine; the plugin's public API file is unchanged.
- The credential store client (PR 3) and the state machine consumer (PR 4), as far as `CredentialStoreClient` and `StateMachine` go.
- `EngineException` and `EngineBridge` (PR 8a), with a test per group of cases.
- The logger (PR 8c).

### Illustrative

- **PR 8a sites.** Only the plugin-owned exceptions that engine code threw (`InvalidUserPoolConfigurationException`, `InvalidOauthConfigurationException`, `CodeValidationException`, `ParseTokenException`, `InvalidGrantException`, `InvalidParameterException`, `UserCancelledException`, the four WebAuthn exceptions) are replaced by `EngineException` cases, because the engine cannot see plugin types. The core auth exceptions (`ServiceException`, `InvalidStateException`, `SignedOutException` and others) are still thrown by engine code. Each such import is tagged `// PR 8a: replaced by EngineException.Xxx`.
- **PR 8b.** Engine files still import core value types (`AuthFactorType`, `MFAType`, `AuthUserAttribute`, `AuthProvider`, sign-in and sign-up results) and `AmplifyException`. Each import is tagged `// PR 8b: replaced by EngineXxx`; 64 imports carry a PR 8a or 8b tag. The two plugin-owned value types the engine used, `AuthFlowType` and `AuthWebUIPrompt`, and the plugin's `AuthConfiguration`, are replaced because the move needed it.
- **PRs 10a to 10d.** Of the 31 use cases, `UpdatePasswordUseCase` and `RememberDeviceUseCase` are engine classes used directly by the plugin, and `FetchAuthSessionUseCase` and `SignInUseCase` are engine classes wrapped by same-named plugin classes. The other 27 are still plugin classes that drive the state machine themselves; PR 10b's seven value-type conversions are among them. `SignInInProgressPolicy` is the one caller-policy option implemented. Declarations are still public `@InternalAmplifyApi`; nothing has returned to `internal`.

### Engine dependencies that the plan does not allow yet

`aws-cognito-engine/build.gradle.kts` declares `api(project(":core"))` and `implementation(project(":aws-core"))`. They stay until PR 8b replaces the core types above and PR 5 moves `setHttpEngine` (used by `CognitoServiceClients`) to `foundation-bridge`. With them, gate G8 (no core dependency) would fail.

### Not done

- PR 1 (golden fixtures and CI gates G2 to G11), PR 2 (tests that reproduce the store bugs), PR 5, PR 11.
- From PR 3: the feature tests still use a mocked store client, not the real one; `loadOrCreateAsfDevice()` and `storeDeviceMetadataIfAbsent()` exist on the client but `AuthEnvironment` does not call them yet; the two configure actions do not send `ConfigurationFailed`; the new instrumentation test is not written; the warning for a long lock wait is not added. The existing instrumentation test is renamed `CredentialStoreMigrationInstrumentationTest`.
- From PR 4: Custom Tabs is not unbound on `close()`; the three blocking calls have not moved to `Dispatchers.IO`.
- PR 10b; from PR 10c, the other caller-policy options; from PR 10d, the engine's use of the kotlinx JSON functions in `AssociateWebAuthnCredentialUseCase`.
- The run-time version check (`CognitoAuthEngine.libraryVersion()`) and `InternalApiConsumerTest`.

### Differences from the plan, for review

- **Additions not in the plan's tables:** `EngineException.AlreadySignedIn` (sign-in's `SignedInException`), `SignInUseCase.PriorStateError` (keeps sign-in's "Sign in failed." fallback message when the state machine is already in an error state), `EngineSession.isCredentialError` (keeps the `InvalidAccountTypeException` wrap for authorization errors), `CognitoServiceClients` (the engine-side SDK clients that the public `AWSCognitoAuthService` now wraps), `KeyedMutex` and `EventConsumer`.
- `AmplifyCredential.isValid()` moved to the engine (`CredentialValidity.kt`), so tests that stub it now name `com.amplifyframework.auth.cognito.engine.CredentialValidityKt`.
- The engine `.api` file is 3,686 lines at the last commit, because every moved declaration is public while the move is in progress. Top-level `@InternalAmplifyApi` declarations are already excluded; the file lists nested classes, companions and generated serializers.

## Tests

At the last commit, `./gradlew :aws-cognito-engine:testDebugUnitTest :aws-auth-cognito:testDebugUnitTest` runs 22 engine tests and 582 plugin tests, 0 failures, 3 skipped. The skipped tests are the three `JsonGenerator` tasks, which are skipped on `main` too.

Tests were changed where a type moved or was replaced, without changing what they check:

- Imports updated for the renamed packages, and tests that pass a logger to engine types use `foundation`'s `Logger`.
- Action, credential store and environment tests mock `EngineConfiguration`, `EngineUserPoolConfiguration` and `CognitoServiceClients` instead of the plugin types.
- `CredentialStoreClientTest` is rewritten for the new client (5 tests: per-call results, one migration per namespace, error wrapping, store-if-absent, independent keys and an empty lock map).
- `WebAuthnHelperTest`, `SignOutUseCaseTest` and `HostedUIHelperTest` check the engine case and its mapped Amplify exception or enum.
- `AWSCognitoAuthPluginTest.verifyEscapeHatch` checks that the escape hatch exposes the engine's SDK clients.
- `UpdatePasswordUseCaseTest` and `RememberDeviceUseCaseTest` moved to the engine with their classes.

New tests:

- Engine: `EventConsumerTest` (order under load from 8 senders, order from one sender, no interleaving when the handler suspends, close stops processing, queued items released at close), `FetchAuthSessionUseCaseTest` (5) and `SignInUseCaseTest` (6, including both in-progress policies).
- Plugin: `StateMachineTests` (no lost updates from 8 threads, resolution order, a read after `send` or after an action's `send` sees that event, a read after close, close stops events, close cancels actions), `StateMachineThreadCountTest` (no `StateMachineContext` threads after 10 configures on one plugin or on 10 plugins), `EngineLoggerTest` (2), `EngineBridgeTest` (5), `EngineUseCaseMappingTest` (6) and `WebAuthnJsonSerializerTest` (4).

`:aws-auth-cognito:compileDebugAndroidTestKotlin` fails on this branch and on `main` alike, because the instrumentation tests read configuration files that are not in the repository.

## Building

```bash
./gradlew :aws-cognito-engine:assembleDebug :aws-auth-cognito:assembleDebug
./gradlew :aws-auth-cognito:apiCheck :aws-cognito-engine:apiCheck
./gradlew :aws-cognito-engine:testDebugUnitTest :aws-auth-cognito:testDebugUnitTest
```

To step through the plan, check out each commit in order; each one compiles.
