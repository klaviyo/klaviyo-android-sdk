# AI Agent Guidelines

Assume the role of an experienced Android SDK developer. Prioritize code quality, maintainability, and a smooth third-party developer experience. Search existing implementations before creating new code; refactor duplicated logic into shared utilities (typically in `sdk/core`). Default to modern, idiomatic Kotlin. Start pull requests in Draft unless told otherwise; fill in the PR template concisely.

## Intro

This is the Android SDK for klaviyo.com, a marketing automation platform.
The SDK is designed to be modular, allowing developers to integrate various features including
analytics, push notifications, and in-app messaging (aka forms).

## Common Commands

### Build Commands

```bash
# Build the entire project
./gradlew build

# Build a specific module (pattern applies to all modules under sdk/)
# Modules: core, analytics, forms, forms-core, push-fcm, location, location-core, inbox
./gradlew :sdk:{module}:build

# Assemble only (compile without testing)
./gradlew assemble

# Generate AAR files (for release)
./gradlew assembleRelease

# Clean and install a fresh debug build:
./gradlew clean && ./gradlew assembleDebug && ./gradlew installDebug
```

### Test Commands

Most of our tests require JAVA 17, and 21 will cause breaking issues because of some of our static
field overrides via reflection.

```bash
# Run all tests in the project
./gradlew test

# Run unit tests for a specific module (same module list as build)
./gradlew :sdk:{module}:testDebugUnitTest

# Run a specific unit test with "--tests" flag
./gradlew :sdk:core:testDebugUnitTest --tests "com.klaviyo.core.KLogTest"
```

### Lint Commands

```bash
# Run ktlint checks across all modules
./gradlew ktlintCheck

# Format code automatically with ktlint
./gradlew ktlintFormat
```

### Version Management

```bash
# Update the SDK version
./bump-version.sh x.y.z
```

## Architecture Overview

The Klaviyo Android SDK is organized into multiple modules, each with specific responsibilities:

### Module Structure

1. **Core Module** (`sdk/core`):
    - Foundation for other modules
    - Provides shared utilities, networking, config management, and lifecycle monitoring
    - Contains the Registry pattern implementation for dependency management

2. **Analytics Module** (`sdk/analytics`):
    - Main entry point via the `Klaviyo` object
    - Handles profile identification and event tracking
    - Manages user state and batches API requests for performance

3. **Push-FCM Module** (`sdk/push-fcm`):
    - Integrates with Firebase Cloud Messaging
    - Manages push token registration and notification display
    - Provides hooks for notification interaction tracking

4. **Forms Module** (`sdk/forms`):
    - Handles in-app form rendering and interaction
    - Connects to Klaviyo's CDN for form content
    - Manages form display timing and user interaction

5. **Forms-Core Module** (`sdk/forms-core`):
    - Auto-registers forms services via ContentProvider
    - Allows forms feature to be excluded at build time without a no-op module

6. **Location Module** (`sdk/location`):
    - Provides location/geofencing capabilities (requires runtime permissions)
    - Depends on location-core for base registration

7. **Location-Core Module** (`sdk/location-core`):
    - Auto-registers location services via ContentProvider (no runtime permissions required)
    - Enables location feature without the full location module

8. **Inbox Module** (`sdk/inbox`):
    - Mobile Inbox implementation: captures delivered Klaviyo pushes into the on-device inbox store
    - Attaches its push capture observer via ContentProvider

### Key Components

1. **Klaviyo Object** (`Klaviyo.kt`):
    - Singleton facade for SDK functionality
    - Main API for developers integrating the SDK
    - Handles initialization and profile management

2. **Registry** (`Registry.kt`):
    - Central service locator for internal components
    - Manages dependencies and lifecycle

3. **State Management** (`KlaviyoState.kt`):
    - Manages current profile information
    - Persists data between app sessions

4. **API Client** (`KlaviyoApiClient.kt`):
    - Handles communication with Klaviyo's Client APIs
    - Batches requests for efficiency
    - Provides retry logic and error handling

## Development Workflow

### Branch Naming & PR Targets

| Prefix | Purpose | May target `master` directly |
|--------|---------|------------------------------|
| `rel/*` | Release branches | Yes |
| `ci/*` | CI/tooling changes (GitHub Actions, scripts, build config) | Yes |
| `docs/*` | Documentation-only changes | Yes |
| `feat/*` | New features | No — target active `rel/*` |
| `{initials}/*` | Personal/WIP branches | No — target active `rel/*` |

A required status check blocks merges to `master` from any branch not in the allowed list. A conventional-commit PR title prefixed with `ci:`, `chore:`, `docs:`, or `rel:` (case-insensitive, scopes allowed) also satisfies the check. The check judges each PR by its own base branch, read from the GitHub API. It doesn't use `github.base_ref`, which reports the stack's base for a PR inside a GitHub stack, so a PR stacked on another PR's branch is not treated as targeting `master`. The check posts a comment with retargeting instructions and applies a `needs: release branch` label. To bypass in exceptional cases, a maintainer can add the `manual-merge` label — use sparingly.

### CI/CD Pipeline

The project uses GitHub Actions for CI/CD, particularly for running tests and lint checks on pull requests.
Ensure that relevant tests pass and lint checks are successful before committing any changes.
NEVER use --no-verify as a way to work around pre-commit checks unless prompted.

### Testing Approach

As with production code, when writing tests be DRY. Find common setup, verify, and teardown code
that can be reused across tests. Highly reusable test fixtures can also be moved to the `fixtures` project.

The SDK uses JUnit for unit testing with each module containing its own test directory. Tests follow this pattern:

- `ClassNameTest.kt` for each implementation class
- Typically inherit from `BaseTest.kt` for common mocking utilities and other setup code
- Mock external dependencies using Mockk
- Test both happy paths and error cases
- Prefer verifying log level over exact message content to avoid brittle tests

### Minification (R8)

Before a release, check that new or changed Android code survives minification on both AGP 8 and AGP 9.
AGP 9 sets `android.r8.strictFullModeForKeepRules=true`, so a `-keep` with no member spec no longer keeps constructors.

- Build a minified release of the sample or test app on each AGP version and exercise the new feature.
- Grep logcat for `NoSuchMethodException`, `ClassNotFoundException` and `Failed to create an instance`.
- When something is stripped, add a keep rule with a member spec to the module's `consumer-rules.pro`,
  e.g. `-keep class com.klaviyo.inbox.InboxDatabase_Impl { <init>(); }`.

Known cases: `androidx.work.impl.WorkDatabase_Impl` (MAGE-1199) and `com.klaviyo.inbox.InboxDatabase_Impl` (MAGE-2005).

### Code Style

The project enforces the Kotlin code style using ktlint with some customizations:

- Android-specific rules are enabled
- All code must pass ktlint checks before merging
- Do not use fully qualified names inline, import them instead.
- Do not use wildcard imports, and keep imports organized alphabetically.

Other style guidelines:

- Extract common logic into extensions or utility classes. Typically these can live in the `core`
  module
- Avoid `lateinit` unless absolutely necessary.
- Avoid `!!` (force unwrapping/null assertion operator) - use safe calls (`?.`), elvis operator (`?:`), or proper null checks instead.
- Avoid magic strings/numbers, preferring constants, enums and sealed classes/interfaces.
- Consolidate configuration values in the core `Config` interface unless they are specific to a module.

### Integration Points

When making changes to the SDK, be aware of these important integration points:

1. Public API surfaces (particularly in `Klaviyo.kt`)
2. Version management in `strings.xml` and `versions.properties`
3. Dependencies between modules
4. Android lifecycle handling in `KlaviyoLifecycleMonitor.kt`

### Java Interoperability

When adding or modifying public APIs, verify they are callable from Java in a clean manner.

- Be aware of Kotlin-only types that don't bridge nicely to Java
- Use `@JvmStatic` or wrapper methods for object methods and extensions e.g. in the `Klaviyo` public API facade.
- Use `@JvmOverloads` to generate overloaded methods e.g. for default arguments.

Add Java interop tests for new public APIs (see existing `*JavaApiTest.java` tests) to confirm the Java API surface.

## UI test IDs

Applies to the `sample` app:

- Every new interactive or asserted-on control gets a snake_case `Modifier.testTag`, defined as a constant in [`sample/src/main/java/com/klaviyo/sample/TestTags.kt`](sample/src/main/java/com/klaviyo/sample/TestTags.kt) (never an inline string).
- Before adding a tag, check the existing names and reuse the shared name for a control that also exists in the other SDK example apps.
- When you rename or remove a control, update its tag and every test or automation that references it.

## Logging Guidelines

Logging should use `Registry.log` with these severity levels:

| Level       | Use For                                                          | Exception?   |
|-------------|------------------------------------------------------------------|--------------|
| **VERBOSE** | Troubleshooting: detailed flow updates, minor state transitions  | No           |
| **DEBUG**   | Diagnostics: Service status transitions status, configuration    | No           |
| **INFO**    | Significant events or user actions                               | No           |
| **WARNING** | Degraded functionality with fallback, retries, missing resources | If Available |
| **ERROR**   | Operational failures, unrecoverable errors, exceptions           | Always       |
| **WTF**     | Impossible states indicating SDK bugs                            | Always       |

By default, we only log warning+ in debug builds, and error+ in production.
The developer can add a manifest property to view more verbose logging in their debug builds.
During code reviews or pre-commit checks, check we're using appropriate levels for any new logs.

## Code Review

CodeRabbit is active on this repo and auto-reviews PRs. It reads this file as a code guidelines
source. When performing code reviews, avoid re-surfacing findings CodeRabbit may have already flagged.
If you notice patterns worth encoding as review guidance, suggest adding them to `.coderabbit.yaml`.
