# FlykPicks Android — Implementation Plan

Tracks the port of FlykPicks iOS to native Android, phase by phase.

**Sources of truth**

| What | Where |
|---|---|
| Android spec | `../../iOS/FlykPicks-iOS/ANDROID_BLUEPRINT.md` (cited below as §n) |
| iOS source (wins when the blueprint is silent or ambiguous) | `../../iOS/FlykPicks-iOS/FlykPicks-iOS/` (`Models/`, `API/`, `Service/`, `Stores/`, `Views/`, `Components/`, `Styles/`) |
| Supporting docs | `../../iOS/FlykPicks-iOS/` — `FEATURE-INVENTORY-FlykPicks.md`, `ARCHITECTURE-FlykPicks.md`, `PRD-FlykPicks.md`, `GAP-ANALYSIS-FlykPicks.md`, `docs/OPEN_QUESTIONS.md`, `docs/IOS-FEATURE-018-api-spec.md` |
| Backend source (wins on wire contracts) and its gaps | `../../java/FlickPicks/` (read-only); what's missing or broken there, and what Android owes in return, is in `backend-gaps.md`, written for the backend owner |

**How to use this file**

- Work one phase at a time, in order; later phases depend on earlier ones. A phase can be split across sessions.
- Tick tasks as they land (`- [x]`) and update the status table.
- A phase is **done** when every "Done when" item holds **and** `./gradlew assembleDebug testDebugUnitTest` is green.
- Any deviation from the blueprint gets a row in [Decisions](#decisions--deviations). Resolve [Open questions](#open-questions) before or during the phase that needs them, and record the answer inline.

Status legend: ✅ done · 🟡 in progress · ⬜ not started · ⛔ blocked

---

## Status

| #   | Phase                                                                                            | Status | Depends on |
| --- | ------------------------------------------------------------------------------------------------ | ------ | ---------- |
| 0   | [Project foundation](#phase-0--project-foundation)                                               | ✅      | —          |
| 1   | [Core data & networking](#phase-1--core-data--networking)                                        | ✅      | 0          |
| 2   | [Design system components](#phase-2--design-system-components)                                   | ✅      | 0          |
| 3   | [App shell & navigation](#phase-3--app-shell--navigation)                                        | ✅      | 1, 2       |
| 4   | [Authentication flows](#phase-4--authentication-flows)                                           | 🟡     | 3          |
| 5   | [Library](#phase-5--library)                                                                     | 🟡     | 4          |
| 6   | [Search & discovery](#phase-6--search--discovery)                                                | 🟡     | 5          |
| 7   | [Profile root & feature flags](#phase-7--profile-root--feature-flags)                            | 🟡     | 4          |
| 8   | [Security settings](#phase-8--security-settings)                                                 | 🟡     | 7          |
| 9   | [Payments, addresses & membership](#phase-9--payments-addresses--membership)                     | 🟡     | 7          |
| 10  | [Orders & disputes](#phase-10--orders--disputes)                                                 | 🟡     | 9          |
| 11  | [Seller, insights, referral & notifications](#phase-11--seller-insights-referral--notifications) | 🟡     | 7          |
| 12  | [Barcode scanning](#phase-12--barcode-scanning)                                                  | 🟡     | 6          |
| 13  | [Telemetry & impressions](#phase-13--telemetry--impressions)                                     | 🟡     | 6          |
| —   | [Backend follow-ups](#backend-follow-ups)                                                        | ⬜      | 1–13       |
| 14  | [Hardening & release readiness](#phase-14--hardening--release-readiness)                         | ⬜      | all        |

Phases 1 and 2 can run in parallel. After Phase 4, phases 5–6 (content) and 7–11 (profile) are independent tracks.

---

## Phase 0 — Project foundation

- [x] Convert the Android Studio template (Java, `com.example.flick_picks_android`) to Kotlin + Jetpack Compose with package and applicationId `com.flykpicks.android`
- [x] Gradle: AGP 9.4.1 built-in Kotlin, Kotlin 2.4.20, Compose BOM 2026.09.00, KSP 2.3.12, Hilt 2.60.1
- [x] Version catalog declares the full §1 stack (Retrofit/OkHttp/Moshi, Coil, Navigation, Hilt, CameraX, ML Kit, ZXing, Stripe, Biometric, Browser, security-crypto), so dependency conflicts show up now
- [x] `BuildConfig.API_BASE_URL` per build type and `BuildConfig.STRIPE_PUBLISHABLE_KEY`, read from `local.properties` or env vars (see [Working notes](#working-notes))
- [x] Cleartext HTTP allowed **only in debug builds** (`src/debug` network security config), because the dev API is plain HTTP
- [x] `@HiltAndroidApp FlykPicksApp` (Stripe init, skipped when no key is configured), `@AndroidEntryPoint MainActivity`, edge-to-edge
- [x] Design tokens: `FlykColors`, `FlykTypography`, `FlykShapes`, `DS` spacing, `FlykPicksTheme` (§3.1–3.4, §3.7)
- [x] Window theme on the cream background (no white flash before Compose draws)
- [x] Template Java tests replaced with Kotlin tests (`AppConfigTest`, `AppContextTest`)
- [x] Smoke test: the debug APK installs and launches on the API 37 emulator

**Done when:** ✅ `assembleDebug` + `testDebugUnitTest` green; app launches and shows the placeholder wordmark screen.

---

## Phase 1 — Core data & networking

Blueprint §6, §7, §8.1–8.2, §16, Appendix C. No UI. **Wire formats follow the iOS source, not the blueprint.** The blueprint's errors are listed in `ios-gaps.md` → "ANDROID_BLUEPRINT.md corrections".

**Models** (`model/…`)
- [x] Resolved Q1–Q3 (and Q4, Q6–Q8, Q12) from the iOS source
- [x] Auth models + `LoginOutcome`, `AuthError` (`deviceID` / `userID` keys; absent optional fields omitted)
- [x] Profile, MFA (+ `MFAError`), sessions/devices
- [x] Orders (+ `OrderError.map409`), disputes, payment, addresses, membership (+ hard-coded tier catalog), notifications
- [x] Seller, insights, referral, feature flags (`FeatureFlagKey` checked against iOS)
- [x] Inventory/media DTOs, `MediaItemImpl`, `LibraryItemImpl`; SCREAMING_SNAKE enums with `fromRaw()` + iOS fallbacks
- [x] `PaginatedResponse`, `ApiErrorEnvelope`, `ApiError`, `UserFacingError` / `userFacingMessage`
- [x] Mappers: `InventoryTitleDTO.toLibraryItems()`, media DTO → `MediaItemImpl` (two genres joined with " • ")

**JSON**
- [x] Moshi codegen only (no reflection); camelCase properties + `@Json(name = …)` (D10)
- [x] `MediaItem` adapter: picks movie vs. TV by shape, trying `media_type` first
- [x] `@Lenient` lists (skip malformed elements); applies at the Retrofit method level
- [x] `PublicNameSource` falls back on unknown values; other enums stay `String` on the wire and use `fromRaw()` fallbacks

**HTTP**
- [x] `ApiClient` builders shared by Hilt and tests; `BASIC` logging with the token header redacted, debug only
- [x] `TelemetryInterceptor` + `TelemetrySession` (second-precision `X-Flyk-Client-Ts`, skipped for `/media/poster`)
- [x] `AuthInterceptor`; `@Unauthenticated` endpoints never get a bearer token or trigger a refresh
- [x] `TokenAuthenticator` (D2, D14): single-flight refresh on a separate client, one retry per request, `token_revoked` / rejected refresh → clear the session + `SessionEvents`
- [x] `ApiErrorCallAdapterFactory` + `ApiErrorMapper`: every call fails with `ApiError` (429 deadline clamped to 1 s–15 min, empty 2xx → `Decoding`, `Unit` endpoints accept 204)
- [x] Per-endpoint typed errors in the services, matching iOS (`AuthError`, `MFAError`, `OrderError`, `MembershipError`, `PaymentError`, `AddressError`, `BarcodeServiceError`)
- [x] Retrofit interfaces for every endpoint iOS calls: all of §16 plus `/v1/media/{id}`, `/v1/media/tv/{id}/seasons`, `/v1/search/barcode`, `/v1/media/submissions`, `/v1/telemetry/impressions`
- [x] `X-Flyk-Source` values from iOS (`recommendation.*`, `library.detail`, `search.*`)

**Storage & identity**
- [x] `TokenStore` (iOS key names; atomic writes; `clear()` keeps device trust) over `SecureStore`
- [x] `KeystoreSecureStore`: AES-256-GCM, Keystore key, pref key bound in as AAD, unreadable values dropped (D3)
- [x] Secure prefs excluded from backup and device transfer
- [x] `DeviceIdProvider` (ANDROID_ID, falling back to a persisted UUID; "Manufacturer Model (Android N)" name), injected

**DI**
- [x] `AppModule` (Clock, IO dispatcher, SecureStore, DeviceIdProvider), `NetworkModule`, `ServiceModule`; services are `@Inject` singletons
- [x] Hilt test runner + `DependencyGraphTest` (injects every service on a device)

**Tests**: 77 JVM tests (MockWebServer against the production stack) + 3 instrumented test classes
- [x] Headers: bearer, telemetry (and the poster exclusion), `X-Flyk-Source`, relative paths under the base URL
- [x] Refresh: one refresh shared by concurrent 401s, retry at most once, revoked / rejected / 5xx-refresh behavior, unauthenticated 401s
- [x] Error mapping: envelope, raw body, empty, all three 429 deadline sources + clamping, decoding, offline
- [x] Wire format: key names, null omission, renamed booleans, enum fallbacks, `MediaItem` shapes, lenient lists via Retrofit
- [x] Services: login/MFA/trust handling, OTP/recovery mapping, logout, MFA disable, orders, membership, payments, barcode, library payloads, genres
- [x] `KeystoreSecureStore` on a device: round trip, ciphertext not readable, tamper and swap detection

**Done when:** ✅ every endpoint is callable through an injected service; unit and instrumented tests pass.

**Carried forward:** the library fetch reads only page 1, like iOS (ios-gaps G16) → Phase 5.

---

## Phase 2 — Design system components

Blueprint §3.5–3.6, §11.1–11.16, §11.19. **Visuals follow the iOS source, not the blueprint**; the blueprint's errors are listed in `ios-gaps.md` → "ANDROID_BLUEPRINT.md corrections". Each component has a `@Preview`.

- [x] Font decision (D12): the platform serif, as iOS uses the system serif
- [x] Palette corrected to the iOS `DS` values; iOS text styles as `FlykType` (1pt = 1sp)
- [x] Textile background and ink-paper texture (§3.5–3.6, `ui/theme/Textures.kt`). On iOS, ink-paper is the TopBand's texture, not a text effect
- [x] `DecoTextField`, `DecoSecureField`, `DecoSearchField` (§11.1–11.3): autofill content types, show/hide password, IME action hook
- [x] `DecoButton`, `DecoCTAButton` (primary / danger = ember, loading) (§11.4–11.5)
- [x] `Modifier.decoCard()`, `DecoSectionHeader` (§11.7–11.8), plus `ErrorBanner` and `BrassRule`, which the auth and profile screens use
- [x] `DecoAuthScreen` (§11.9): top-aligned like iOS, `imePadding`, 400dp max width
- [x] `AsyncPosterImage` (§11.10): Coil 3 on the shared connection pool, iOS placeholder and backfill retries, token only to the API origin (D19)
- [x] `WordmarkHeader`, `TopBand` (D18), `HeaderStats` (§11.14–11.16)
- [x] `SearchRowPosterCard`, `LibraryRowPosterCard` (long-press "Remove from library"), `SearchGenreRow`, `LibraryGenreRow` (§11.11–11.13)
- [x] `NavRow` (§10.8): icon, label, chevron; null `onClick` gives the inert "Appearance" style. No badge: iOS has none
- [x] `ToastStore` (2 s, as on iOS) + `ToastOverlay` (§9.7, §11.19)
- [x] Not ported, because iOS never uses them: `DecoFrame`, `DecoSelectorButton`, `PosterHeaderView` (D17)
- [x] Side-by-side with iOS: the login-screen components against the iOS app on an iPhone 16 simulator (matching metrics); the rest on the emulator against the iOS source, since other iOS screens need a signed-in session

**Done when:** ✅ every component renders in previews; `ui/gallery/ComponentGallery.kt` shows them all together and is what the app launches into until Phase 3.

**Tests:** 14 new JVM tests (91 total): poster URL resolution, backfill retry timing, the image client's token scope and refresh, toast timing.

---

## Phase 3 — App shell & navigation

Blueprint §4. **Behavior follows iOS `RootView`** where it differs from §4.

- [x] `NavRoutes` (string routes, D7), adjusted to the screens iOS actually has (D21)
- [x] `RootNavigation`: auth graph while signed out, tabbed app while signed in; each side owns its NavController, so switching discards the other's back stack
- [x] `AuthViewModel` shell state (activity-scoped, iOS `AuthStore`): session restored from `TokenStore`, `SessionEvents` → Login with "Your session expired…", tab requests, backup-code alert. Phase 4 adds the sign-in calls
- [x] `MainScaffold`: iOS-style ink tab bar (Library / Discover / Profile, D23); one NavHost with a nested graph per tab
- [x] Tabs keep their back stacks except Discover, which resets when you leave it (as on iOS); re-selecting a tab pops it to its first screen
- [x] Placeholder screen for every route (`PlaceholderScreens.kt`, `MainGraphs.kt`), plus placeholder sign-in / sign-out / alert / toast triggers. The Phase 2 gallery is reachable from the placeholder Profile
- [x] Overlays: toast 31dp above the tab bar (iOS position), backup-code `AlertDialog` ("Go to Security" switches to Profile)
- [x] `pendingTabSelection` → programmatic tab switch
- [x] Force logout from the network layer returns to Login (`AuthViewModelTest`)
- [x] System bar icons follow the surface behind them: `TopBand` and the tab bar set light icons, `DecoTopBar` and the auth screens dark (`SystemBars.kt`)
- [x] Back: pops within the tab, then returns to Library, then leaves the app. Pushes slide like iOS; tab switches are instant
- [x] `DecoTopBar` for pushed screens (D22)

**Done when:** ✅ every route is reachable with placeholder auth, and tab / back-stack behavior matches iOS (`MainNavigationTest`, 7 on-device tests; checked by hand on the API 37 emulator).

**Tests:** 6 JVM (`AuthViewModelTest`, 97 total) + 7 instrumented (`MainNavigationTest`, 14 total). AndroidX Test bumped to Espresso 3.7.0 / ext-junit 1.3.0: the template's Espresso 3.5.1 crashes on API 37.

---

## Phase 4 — Authentication flows

Blueprint §8.3, §8.5, §8.6, §9.1, §10.1–10.4. **Screens and behavior follow the iOS views** (`LoginView`, `MFAChallengeView`, `RegistrationView`, `ForgotPassword*View`).

- [x] `AuthViewModel` (activity-scoped, iOS `AuthStore`): login, MFA verify / cancel, logout, session restore and expiry, tab requests, backup-code alert. Field text is Compose state so typing stays synchronous; the Phase 3 placeholders are gone
- [x] Registration, recovery and the MFA reset request have their own ViewModels (D24)
- [x] Login: email → Next → password → Go, error banner, rate-limit countdown "Try again in Ns" (iOS counts seconds, D25), stored trust token sent, "Forgot password?" only when the cached flag is on (Q4)
- [x] MFA challenge (Q13): fixed subtitle, one free-text field (whitespace stripped, no auto-submit), 30-day "remember this device" toggle, a wrong code clears the field and keeps the challenge, invalid / expired / locked returns to Login with the message, back cancels
- [x] Backup-code alert (Q14) after every backup-code sign-in
- [x] Collect `SessionEvents` → Login with "Your session expired. Please sign in again." (Phase 3)
- [x] MFA reset sheet ("Can't access any of your methods?"): same confirmation whether or not the account exists; state cleared when the sheet closes
- [x] Registration → "Check Your Email" (no auto-login), resend with its own countdown, "Back to sign in" pre-fills Login's email
- [x] Email verification link handling (Q9): not handled in the app, as on iOS. `AuthService.verifyEmail` stays unused
- [x] Forgot password: one route with steps (email → 6-digit code, auto-submit → new password → done); back walks the steps; too many attempts locks with "Start Over". No resend on the code step, as on iOS (D25)
- [x] Logout: revokes the session, signs out locally even if the call fails, keeps device trust, clears the fields. There are no per-user stores yet; Phase 5 adds the reset rule (ios-gaps G21)
- [x] `FeatureFlagStore` (cached flags, refreshed after sign-in); Phase 7 builds on it
- [x] Fixed: the fields' clear (×) and show-password buttons took keyboard focus, so with a hardware keyboard Enter on Email moved onto × and the next Enter cleared the email. They're out of the focus order now (`DecoFieldsTest`)
- [x] Tests for every `LoginOutcome` / error branch and the other flows, against the production stack and a mock server
- [ ] Check against the dev API. It was unreachable on 2026-10-08; every flow was clicked through on the emulator against a scripted mock instead (see Working notes)

**Done when:** login (with and without MFA), registration, recovery and logout all work against the dev API. Everything but the dev-API run holds.

**Tests:** 36 new JVM tests (135 total): `AuthViewModelTest`, `AuthFlowViewModelsTest`, `FeatureFlagStoreTest`, plus a path-routing MockWebServer helper (`Routes`). 2 new instrumented tests (`DecoFieldsTest`, 16 total).

---

## Phase 5 — Library

Blueprint §9.2, §10.7, §11.13, §11.18, Appendix A. **Screens and behavior follow the iOS views** (`LibraryView`, `LibraryItemDetailView`, `TVSeasonDetailView`, `EditLibraryItemSheet`); where iOS has a bug, Android does what it intends (D30). Paging and payloads were checked against the backend source (`UserInventoryController`).

- [x] `GenreStore` wrapping `GenreService.load()`: loads once, callers arriving mid-load wait for it, a failure is silent (unknown genres show "—") and the next caller retries. Loaded on sign-in and on a signed-in cold start; every library load waits for it (ios-gaps G23)
- [x] Library pagination: the server gives 20 titles a page by default and 100 at most, so the fetch reads every page at `limit=100` (ios-gaps G16)
- [x] Per-user state resets when the session changes hands: stores implement `PerUserState`, bound into a Hilt set that `AuthViewModel` resets on sign-out, on session expiry and on sign-in; a result still in flight for the old account is dropped (ios-gaps G21). Only the library is in the set so far: Phases 6 and 7 add theirs
- [x] `LibraryStore` (app-wide, D28) + `LibraryViewModel`: load, `item(id)`, `items(forTitleId)`, `isSeasonOwned`; edit and remove show at once and roll back on failure (D29); seasons update; add from search (used by Phase 6)
- [x] `LibraryScreen`: title filter as you type (ios-gaps G22), `HeaderStats`, genre rows, and one of loading / error with retry / empty / no results (ios-gaps G26). Reloads each time it comes back into view, as on iOS
- [x] Remove item: long-press → confirmation dialog; a refusal puts the copy back and says why
- [x] `LibraryItemDetailScreen` (Q5): backdrop (`AsyncDetailImage`), overview, copies with appraisal, and for a series its seasons with "Add All Seasons". Closes itself when the title has left the library (ios-gaps G27)
- [x] `TVSeasonDetailScreen`: which copies own the season; add it to a copy or take it off one; taking off a copy's last season removes the copy, after a confirmation
- [x] `EditLibraryItemSheet`: format and condition menus, Save, "Remove from library" behind a confirmation; errors show in the sheet; it can't be dismissed mid-request
- [x] Every change the server accepts emits `LibraryStore.changes` (iOS `onDidChangeLibrary`). Phase 6 has recommendations mark `LIBRARY_CHANGED` stale from it
- [x] Fixed along the way: the poster fallback URL sent `mediaID` where the server takes `flyksId` (copied from iOS in Phase 2, ios-gaps G25); the detail image now carries the telemetry headers the backend counts detail views by
- [ ] Check against the dev API, with Phase 4's. Every flow was clicked through on the emulator against a scripted mock instead

**Done when:** you can view, filter, edit, re-season and remove library items, and the list stays consistent when the network fails. Everything but the dev-API run holds.

**Tests:** 60 new JVM tests (195 total): `LibraryStoreTest` (paging, optimistic changes and rollback, loads racing changes, account switches), `GenreStoreTest`, `LibraryViewModelTest`, `LibraryItemDetailViewModelTest`, plus additions to `AuthViewModelTest`, `ImageClientTest`, `PosterLoadingTest` and `MappingTest`. 13 new on-device tests (30 total): `LibraryScreensTest`, and the per-user set in `DependencyGraphTest`. `MainNavigationTest` now runs the shell over a stand-in Library graph (D31).

---

## Phase 6 — Search & discovery

Blueprint §9.3–9.4, §10.5–10.6, §11.11–11.12, §11.17. **Screens and behavior follow the iOS views** (`SearchView`, `SearchItemDetailView`, `AddToLibrarySheet`) and stores (`RecommendationsStore`, `SearchStore`, `SearchScreenState`); where iOS has a bug, Android does what it intends (D33).

- [x] `RecommendationsStore` (app-wide, D32): the 8 rows fetched in parallel after the genres; popular / top-rated kept for the session, "Because You Own It" reloaded on library changes, "Based on Searches" after each search. `loadIfNeeded` (callers mid-load wait), `refresh` (pull to refresh), `refreshSection` (a row's Retry), `markStale`. Each row keeps only its latest fetch's answer; search-history rows leave out what the matching "Because You Own It" row shows
- [x] `LibraryStore.changes` and `SearchStore.completions` → `markStale`. Like iOS, a stale row reloads right away (the blueprint says on next appearance); a change during the first load re-asks the affected rows (ios-gaps G35). `LibraryViewModel.load` starts `loadIfNeeded` after the library, as iOS `LibraryView` does
- [x] Per-user: `RecommendationsStore` and `SearchStore` are in the `PerUserState` set. Titles are mapped only after `GenreStore.loadIfNeeded()`
- [x] `SearchStore` (results, iOS `SearchStore`) + `SearchViewModel` (query, has-searched, iOS `SearchScreenState`). The detail stack is the Discover tab's back stack; leaving the tab pops it and ends the ViewModel, which clears the results (D32)
- [x] `SearchScreen`: the 8 rows (skeletons until the first answer, "Nothing to show yet.", "Couldn't load this section." + Retry), pull to refresh; searching spinner; results by genre; "No results found"; a failed search shows why with "Try Again" (iOS says "No results found", ios-gaps G5)
- [x] `X-Flyk-Source` on every search / recommendation / detail call: rows send their `recommendation.*` source, and a title opened from a row sends it with its attribution call, backdrop and seasons (checked request by request against the mock)
- [x] `SearchItemDetailScreen`: backdrop, title, "date • genres", type chip, "Overview:", "Add To Inventory"; seasons are fetched for the add sheet (iOS shows no season list here). The attribution call (`fetchMediaItem`) runs in the application scope and never blocks the screen. "In Your Library" chip when a copy is owned (not on iOS; D33). After process death the title comes from that call
- [x] `AddToLibrarySheet`: format and condition; for a series, "All Seasons" or pick → confirm → a format and condition per season, sent as one copy per format and condition → `LibraryStore.addFromSearchItem`. If a later copy fails, the seasons already added leave the selection (iOS re-adds them, ios-gaps G34). Format shows display names (iOS shows raw values, G33). Condition offers "Not sure" (`UNKNOWN`, DEC-44) and starts on it, for the copy and each season (CLI-58)
- [x] Searching marks `SEARCH_PERFORMED` stale (only a search the server answered, as iOS)
- [x] Shared with the Library: `groupByPrimaryGenre`, `LoadErrorNotice` / `EmptyNotice`, `GroupedCard` / `GroupedDivider`, `DetailHeroBanner`, `PosterRowFrame`, and the edit sheet's sheet parts (`LibraryItemSheet`, `SheetTopBar`, `SheetTitleCard`, `ValueMenu`, …)
- [ ] Check against the dev API, with Phases 4–5's. Every flow was clicked through on the emulator against a scripted mock instead

**Done when:** you can discover titles, search, open details and add to the library from search, and the library and recommendations update. Everything but the dev-API run holds.

**Tests:** 38 new JVM tests (233 total): `RecommendationsStoreTest` (parallel load, sources, staleness and its races, dedupe, reset), `SearchViewModelTest`, `SearchItemDetailViewModelTest` (attribution, seasons, process death, every add path incl. partial failure), one in `LibraryViewModelTest`. 12 new on-device tests (42 total): `SearchScreensTest`, and the per-user set in `DependencyGraphTest`. `MainNavigationTest` now runs the shell over stand-in Library and Discover graphs (D31).

---

## Phase 7 — Profile root & feature flags

Blueprint §9.5–9.6, §10.8, §12. **Screens and behavior follow the iOS views** (`ProfileView`, `ProfileHeaderView`, `EditProfileSheet`, `HelpSupportView`) and `ProfileStore`; where iOS has a bug, Android does what it intends (D35). Profile and avatar payloads and errors were checked against the backend source (`UserController`, `AvatarController`, `AvatarService`, `UserService`).

- [x] Feature flags in Profile: `FeatureFlagStore` (Phase 4) already caches, refreshes after sign-in and reads a missing key as `false`; Profile also refreshes them each time it comes into view, as iOS does
- [x] `ProfileStore` (app-wide, D36) + `ProfileViewModel`: profile and membership fetched in parallel; the cached profile shows first. Per-user: in the `PerUserState` set; the cache is used only for the session's user id and is deleted when the session changes hands (ios-gaps G21); left out of backups. Like iOS, the profile is fetched only when the header is on, and membership isn't cached
- [x] `ProfileScreen`: header card (flag) with avatar, public name, role chips and tier; Account / Activity / Preferences / Support with each row gated by its flag, in iOS order; "Appearance" listed but inert, as on iOS; Log Out asks first (blueprint; iOS doesn't). "Profile unavailable" offers Try Again
- [x] Edit profile: first, last and display name, public-name source; only changed fields are sent, trimmed. A taken or invalid display name shows under the field and the sheet stays open (iOS closes it and shows nothing, ios-gaps G38); the sheet can't be closed mid-save
- [x] Avatar: system photo picker (no permission) → decoded and re-encoded as a JPEG of at most 1024 px a side → multipart `avatar` part; remove. The server takes only JPEG / PNG up to 5 MB, so iOS's raw HEIC uploads fail (ios-gaps G37). Failures say why
- [x] `HelpSupportScreen` (Q5): Contact Support and Report a Bug open an email to support (iOS's bug report goes nowhere, ios-gaps G39), and the version. No `AppearanceScreen`: iOS has none, only the inert row (D35)
- [ ] Run the on-device tests (written; not run yet, paused at your request)
- [ ] Click through on the emulator against a scripted mock (paused at your request; the mock is written)
- [ ] Check against the dev API, with Phases 4–6's

**Done when:** profile rows show and hide according to server flags, and profile editing and avatar changes round-trip. Holds in the JVM tests against MockWebServer; the on-device and emulator checks are still to run.

**Tests:** 31 new JVM tests (264 total): `ProfileStoreTest` (parallel load, cache per user id, failures, edits racing a load, multipart upload, removal, reset dropping answers in flight), `ProfileViewModelTest` (menu per flag, edit sheet, avatar). Written, not yet run: 15 new on-device tests (`ProfileScreensTest`, `AvatarPhotoEncoderTest`), the per-user set in `DependencyGraphTest`, and `MainNavigationTest` over a stand-in Profile root.

---

## Phase 8 — Security settings

Blueprint §8.4, §10.9–10.12, §11.21. **Screens and behavior follow the iOS views** (`SecurityView`, `ChangePasswordView`, `MFASetupView`, `ActiveSessionsView`, `MFAQRImage`); where iOS has a bug, Android does what it intends (D39). Every endpoint's errors were checked against the backend source: its MFA errors moved to one table of codes (MFA-10) that iOS, and Phase 1's port of it, no longer matched (D38).

- [x] `SecurityScreen` (§10.9, iOS layout): Account Security (Change Password; MFA with an Enabled / Disabled badge), MFA Methods, Backup Codes, the setup prompt when nothing is on, Sessions, Danger Zone. Reloads each time it comes into view
- [x] Change Password screen (D21) with iOS's checklist (8+ characters, upper, lower, digit, match, differs); the server's reasons (wrong current password, breached password) show as it words them. Success forgets this device's trust (the server withdraws every trust) and closes. Delete Account: password dialog, then the session and this device's trust are forgotten locally and Login says "Your account has been deleted." (no logout call; ios-gaps G43)
- [x] MFA status: the badge on the MFA row, the enabled methods in iOS order
- [x] `MFASetupScreen` SMS: number → code → backup codes; resend a minute after each send (iOS waits only after a resend), or at the server's deadline when it limits resends; "Change" goes back to the number; a code that expired or was guessed too often goes back to the number with the reason (ios-gaps G47)
- [x] `MFASetupScreen` TOTP: QR (`MFAQRImage`, ZXing) + secret + "Can't scan?" URI → code → backup codes. Regenerating from Security now asks for a code from the new secret, which is what activates it, then shows the new backup codes; its cooldown follows the server's deadline (iOS never activates it, ios-gaps G44)
- [x] Disable a method with the password; wrong password, last method, not enrolled and "needs a stronger factor" each say so. Success forgets this device's trust, as on iOS
- [x] Backup codes: generate, or regenerate after a confirmation while some still work; shown once in a full-screen dialog with Copy (marked sensitive for the clipboard preview) and "I've saved…" before Done. That dialog, the regenerate sheet, and the setup screen while a secret shows are kept out of screenshots and recents (`FLAG_SECURE`)
- [x] Devices (iOS "Active Sessions"): sessions and trusted devices merged per device, pull to refresh, local dates. Each row's actions are in a menu (iOS: swipe): Sign Out (not this device), Stop Trusting (this device's also clears its local trust). Revoke all others keeps this device's trust (iOS drops it, ios-gaps G42); Stop Trusting All clears it
- [x] Biometrics (Q10): iOS uses none, so there's nothing to port; `androidx.biometric` removed
- [x] Network fix: a 401 the endpoint answered (`invalid_code`, `invalid_password`) is no longer refreshed and resent (D38, ios-gaps G40)
- [ ] Run the on-device tests (written; not run yet, paused at your request with Phase 7's)
- [ ] Click through on the emulator against a scripted mock (paused at your request)
- [ ] Check against the dev API, with Phases 4–7's

**Done when:** every MFA enrollment and disable path, plus session and device management, works against the dev API. Every path holds in the JVM tests against MockWebServer, with the backend source's codes; the on-device, emulator and dev-API checks are still to run.

**Tests:** 43 new JVM tests (307 total): `SecurityViewModelTest`, `ChangePasswordViewModelTest`, `MFASetupViewModelTest`, `DevicesViewModelTest`, the MFA code table in `ServiceErrorMappingTest` (replacing two tests of the old statuses), and the 401 rule in `AuthNetworkTest`. Written, not yet run: 13 new on-device tests (`SecurityScreensTest`, and `MFAQRImageTest`, which decodes the QR code back to its URI), and `MainNavigationTest` with a stand-in Security screen.

---

## Phase 9 — Payments, addresses & membership

Blueprint §10.13–10.16, §15. **Screens and behavior follow the iOS views** (`PaymentWalletView`, `AddressListView`, `AddressFormView`, `MembershipView`); where iOS falls short, Android does what it intends (D42). Every endpoint was checked against the backend source (`PaymentWalletController` / `PaymentMethodService`, `AddressController` / `ShippingAddressService`, `MembershipController` / `MembershipService`).

- [x] Payment Wallet: saved cards (brand, last 4, expiry, Default badge), "Set as Default" and "Remove" in each row's menu (D39), removal after a confirmation, shown at once and put back if refused, with Retry when Stripe is down. A 502 from any card call reads "Payments temporarily unavailable" (the server passes Stripe's own message through). iOS's "keep one card" mapping isn't ported: the server has no such rule
- [x] Add a card: setup intent → Stripe `PaymentSheet` in setup mode (`rememberPaymentSheet`) → reload, "Card saved". Failures show under "Add Card", as on iOS (not a toast). Without a publishable key in the build, "Add Card" says it isn't available rather than opening a sheet that would crash
- [ ] ⛔ Payouts: the backend has no payout or Stripe Connect endpoints, so there's nothing to show; the section is left out (iOS's call to them breaks its whole wallet, ios-gaps G53). The service calls stay, unused
- [x] Addresses: list with Default badge; tap to edit; "Set as Default" and "Remove" (after a confirmation) in each row's menu. The form has iOS's fields, autofill types and 15 countries (plus the address's own when it's another); every field but line 2 is required; editing keeps whether it's the default. `AddressStore` (per-user) is shared by both screens; after process death the form fetches the list
- [x] Membership: current plan card ("Renews Nov 15, 2026", or "Canceled" and when it ends), the four tiers with "Upgrade" / "Change Plan" and a spinner on the one being changed, the inline error banner, Cancel Membership after iOS's confirmation. A cancelled plan can be resumed from its card (ios-gaps G54). Changes go through `ProfileStore`, so the Profile header follows at once; a profile load already in flight can't put the old plan back
- [ ] ⛔ Billing history: the backend has no endpoint and takes no payment for plans; left out (iOS asks and shows "No billing history yet.")
- [ ] Run the on-device tests (written; not run yet)
- [ ] Click through on the emulator against a scripted mock
- [ ] Add a card with a Stripe test card: needs a publishable key here and the matching secret key on the backend
- [ ] Check against the dev API

**Done when:** you can add a card with a Stripe test card, manage addresses end to end, and change plans. Addresses and plan changes hold in the JVM tests against MockWebServer; adding a card is untested end to end (no Stripe keys); the on-device and emulator checks are still to run.

**Tests:** 37 new JVM tests (391 total): `AddressStoreTest` (load, errors, create and update payloads, removal shown at once and not undone by a load, refusal restored, default, reset), `PaymentWalletViewModelTest` (list, setup intent, Stripe failures, no key, sheet outcomes, default, removal and its retry), `AddressViewModelsTest` (confirmations, a gone address, validation, trimmed payload, edits keeping the default, process death, unlisted country), `MembershipViewModelTest` (fetch into `ProfileStore`, lowercase tier, refused change, resume, cancel and 409, a racing profile load), a bare date in `DateFormattingTest`, and the payment errors in `ServiceErrorMappingTest`. Written, not yet run: 5 on-device tests (`CommerceScreensTest`), and `AddressStore` in `DependencyGraphTest`'s per-user set.

---

## Phase 10 — Orders & disputes

Blueprint §10.18–10.21, Appendix B. **Screens and behavior follow the iOS views** (`OrderHistoryView`, `OrderDetailView`, `DisputeListView`, `DisputeDetailView`, `FileDisputeView`); where iOS falls short, Android does what it intends (D44). Every endpoint was checked against the backend source (`OrderController` / `OrderService` / `OrderRepository`, `DisputeController` and `UserDisputesController` / `DisputeService` / `DisputeRepository`). Its order values are lowercase and its dispute values camelCase; neither iOS nor Phase 1's models used them (D43, ios-gaps G55–G56). Marketplace work is deferred on the backend, and its DEP-07 (not yet done) will answer 404 on these routes at launch; the Profile rows stay behind `profile_order_history_enabled` and `profile_disputes_enabled`, both off by default.

- [x] Shared paging (Appendix B): `PaginatedListState` and `PagedList`. Pages are 1-based and load one at a time; a new filter or a refresh drops whatever is in flight; items stay unique by id. The end of a list loads the next page as it comes into view, or says why it couldn't, with Try Again (D45)
- [x] Orders & Rentals: iOS's Purchases / Rentals control. There's no "All" and no status chips: the server filters by one status at a time, so "Active" can't be asked for. Paged rows show format, color-coded status, date and price; pull to refresh; the tab survives process death. Orders the server made without a title read "Untitled item"
- [x] Order Detail: the item with format and condition, status, price breakdown and total, seller and buyer, tracking (tap copies), timeline steps, a rental's start date, due date and late fee, and "File Dispute" on a delivered order
- [ ] ⛔ Extend Rental: the backend has no rental routes, so it's left out (iOS's always fails, ios-gaps G58). The service call stays, unused
- [x] File a Dispute (Q5): a screen (D21) with iOS's four steps: the order, a reason, a description of 20 or more characters (trimmed), the resolution wanted. From an order it's for that order; from Disputes, the user picks one of their delivered orders (iOS's rule; the server takes any of the buyer's orders). Refusals show above Submit; once filed, the new dispute opens in the form's place. The filing runs in the application scope, so leaving the screen can't cut it short (the server doesn't yet refuse a second dispute on an order)
- [x] Disputes: status chips (All and iOS's five), paged cards with reason, status, order and date, "+" to file one, pull to refresh. The list refreshes when a dispute is filed while it's on the back stack, and the filter survives process death
- [x] Dispute Detail: status and dates, the order as it was when filed, reason, description and desired resolution, and photos and messages when there are any
- [ ] ⛔ Messaging, Accept Resolution, Escalate: the backend has none of these routes (its spec: disputes "can be filed and viewed but never acted upon"). Left out, so a dispute is read-only (ios-gaps G58). The service calls stay, unused
- [ ] Run the on-device tests (written; not run yet)
- [ ] Click through on the emulator against a scripted mock
- [ ] Check against the dev API

**Done when:** you can browse orders and disputes with pagination, extend rentals, and message on and resolve disputes. Browsing, paging and filing hold in the JVM tests against MockWebServer, with the backend's shapes. Extending, messaging and resolving can't be built until the backend has the routes. The on-device and emulator checks are still to run.

**Tests:** 38 new JVM tests (429 total): `PagedListTest` (pages, repeats, a stale answer dropped, refresh, failures), `OrderViewModelsTest` (filter names, the server's values and missing titles, a tab switch mid-load, process death, paging, an order's shape, the dispute rule, a missing order), `DisputeViewModelsTest` (camelCase filters, process death, paging, reloading after a filing, a dispute's shape and a missing one, delivered orders only, a fixed order, the 20-character rule, the payload, a double tap, refusals, leaving mid-filing). Written, not yet run: 8 on-device tests (`OrderScreensTest`, including File a Dispute over fake endpoints), `DisputeFilings` in `DependencyGraphTest`, and `MainNavigationTest` with its own Profile stand-ins (since Phase 9 its address test reached real screens it can't build) and a check of File a Dispute's order argument.

---

## Phase 11 — Seller, insights, referral & notifications

Blueprint §10.17, §10.22–10.24. **Screens and behavior follow the iOS views** (`SellerDashboardView`, `CollectionInsightsView`, `ReferralView`, `NotificationsSettingsView`); where iOS falls short, Android does what it intends (D46). Checked against the backend source: of the four endpoints iOS calls, only the seller dashboard (`SellerDashboardService`) and notification preferences (`NotificationPreferencesService`) exist.

- [x] Seller Dashboard: Total Sales, Active Listings, Avg Rating ("—" before any rating), the last 30 days' revenue, and the recent reviews with stars and formatted dates. A review without a name, comment or date still shows (ios-gaps G65). Nothing on the backend writes reviews or completes orders yet, so it reads zero (G66)
- [x] Collection Insights, worked out from the library because the backend has no insights endpoint, though the flag is on by default (D47, ios-gaps G63). Shows the estimated value from real appraisals only, with how many items it covers, total items, format and genre bars (by each title's first genre, top 8), and the most valuable copies in place of "rarest" (the server keeps no rarity). It follows the library, and loads it after process death
- [ ] ⛔ Invite Friends: the backend has no referral endpoint. The row isn't offered whatever its flag says (it's off by default), and there's no screen (D47, ios-gaps G64). The service call stays, unused
- [x] Notifications: the master switch and push and email for each category, each change shown at once and put back with iOS's message if refused. The master switch is the server's `pushEnabled` and sends it alone; each category switch sends only its own flag (EP-070, G61 fixed). Changes go at once from the application scope: the server changes only the flag sent, so they no longer undo each other (D48, G62). The server's list is shown in its order, and Promotions says it is off unless turned on. While the master is off, the Push switches are greyed and a footer says the choices are kept. Per-user `NotificationPreferencesStore` (CLI-50)
- [x] Push delivery (Q11, CLI-50, as iOS CLI-17): FCM. The token goes to EP-084 at a signed-in launch, at every sign-in and when FCM issues a new one, once per session (`PushRegistrar`). Channels are named after the categories, with the server's ids (`library_reminders`, `promotions`, `test`). A push shows while the app is open; a tap opens the app where it was and nothing else (DEC-35; `singleTop`). `POST_NOTIFICATIONS` is asked for only when a Push switch is turned on or a test is sent; a refusal offers Android Settings. "Send Test Notification" (EP-087) says what the server answered and registers again when it finds no live install. The Google Services plugin applies only when `app/google-services.json` exists, which waits on the backend's OPS-25 (no Firebase project yet); without it the app builds and runs with no token
- [ ] Run the on-device tests (written; not run yet)
- [ ] Click through on the emulator against a scripted mock
- [ ] Check against the dev API

**Done when:** every flagged profile destination is functional. Every destination the Profile menu offers now opens a working screen: Collection Insights from the library, the rest against the backend's shapes in the JVM tests. Invite Friends isn't offered, because there's nothing for it to call. The on-device and emulator checks are still to run.

**Tests:** 23 new JVM tests (452 total): `NotificationPreferencesStoreTest` (load, a change shown and sent, a refusal put back, one at a time, a later change to the same category kept, master off and on, a partly failed master change, a change of account, the screen's error), `InsightsTest` (appraisals only, no appraisals, formats, genres, most valuable, whole dollars, loading the library, the dashboard's shape, an unrated seller, a failed dashboard), and Invite Friends never offered in `ProfileViewModelTest`. Written, not yet run: 3 on-device tests (`AccountExtrasScreensTest`) and `NotificationPreferencesStore` in `DependencyGraphTest`'s per-user set.

---

## Phase 12 — Barcode scanning

Blueprint §11.20, §14. **Screens and behavior follow the iOS views** (`BarcodeFlowView`, `BarcodeScannerView`) and `BarcodeScanStore`; where iOS falls short, Android does what it intends (D40). The endpoints were checked against the backend source (`BarcodeController`, `BarcodeCatalogService`, `Upc`) and spec (EP-029a–d): both have shipped, and since DEP-16 (2026-10-14) the lookup answers an envelope that iOS's commented-out code doesn't expect (ios-gaps G13).

- [x] `CAMERA` in the manifest, with the camera features optional so devices without one still get the app (the scanner then says it isn't supported, as iOS does). Asked for when the scanner opens; if the system wants a reason first, the scanner gives iOS's ("FlykPicks uses the camera to scan barcodes on your physical media.") with "Allow Camera"; once the system stops asking, "Open Settings", re-checked on return (iOS shows a black screen, ios-gaps G48)
- [x] `BarcodeScannerView`: CameraX `LifecycleCameraController` preview (TextureView, so the sheet can slide and clip it) + ML Kit on 1280×720 frames, reading EAN-13 (ISBNs included), UPC-A and UPC-E as iOS does. The first read is reported once; the camera unbinds when the step leaves. Haptic on the read, an aiming frame and iOS's "Point at the barcode…" hint. No icon in Material looks like iOS's `barcode.viewfinder`, so it's drawn (`BarcodeViewfinder`)
- [x] Barcode button between the search field and the search arrow, brass, as on iOS
- [x] `BarcodeFlowSheet` over Discover: camera → "Looking up barcode…" over the camera → "Title Found" (View Details / Scan Again), or "Tell Us About This Title" (title, type, year, season for a series, format, edition, distributor) → "Searching TMDB…" → "Is This Your Title?" (That's It / No, Try Again). A failed lookup goes to the form, as on iOS; a refused submission shows why above the form, filled in as sent. A title opens in `SearchItemDetailScreen` with `search.barcode`, found at once through `SearchStore` (D40)
- [x] `BarcodeService`: the lookup reads the title from DEP-16's `{item, status, …}` (D40); 404 is "unknown". Submission: 422 `no_match` and 502 keep iOS's messages
- [x] `SheetTopBar` takes a leading label ("Scan Again"), and a title too long to center between the buttons moves aside instead of under them, as iOS's navigation bar does
- [ ] Run the on-device tests (written; not run yet)
- [ ] Click through on the emulator against a scripted mock, with the camera fed a generated barcode (`-camera-back imagefile:`)
- [ ] Scan a real disc on a device, against the dev API

**Done when:** scanning a real disc barcode opens the matching title. Every step holds in the JVM tests against MockWebServer; the on-device, emulator and real-disc checks are still to run.

**Tests:** 23 new JVM tests (330 total): `BarcodeScanViewModelTest` (lookup and its envelope, the bare title of older servers read as unknown, the raw UPC and `search.barcode`, unknown and failed lookups, reads ignored while one is in flight or the sheet is closed, answers dropped after Scan Again or closing, the submission's payload for a film and a series, `no_match` / 502, the form kept for "No, Try Again", opening the title on the detail screen) and submission errors in `ServiceErrorMappingTest`. Written, not yet run: 18 on-device tests: `BarcodeFlowTest` (every step, the form's fields, the camera-access messages, the bar title at 360dp), `DiscBarcodeDecodingTest` (ML Kit reads ZXing-drawn EAN-13, UPC-A, UPC-E and ISBN barcodes as printed, and ignores QR codes), the barcode button in `SearchScreensTest`.

**Not built:** voting on a barcode's title and flagging it as wrong (DEP-16, EP-029c/d), and showing a disputed barcode's alternatives. The backend spec asks clients for them; iOS has none.

---

## Phase 13 — Telemetry & impressions

Blueprint §13. **Behavior follows iOS** (`ImpressionBatcher`, `SearchView.RecommendationRow`, `TelemetrySession`) **and the backend's client brief** (`docs/IOS_TELEMETRY_INTEGRATION.md`, with `TelemetryController`, `ImpressionIngestService` and `TelemetryHeaders`), which is the contract; where iOS falls short of it, Android follows the brief (D41).

- [x] Session id: one per app launch, on every request but posters (Phase 1; checked). iOS does the same; the brief asks for one per foreground run (Q15)
- [x] `X-Flyk-Platform: android` and `X-Flyk-App-Version` (version name) on every request but posters. The server tags their absence; iOS sends neither (ios-gaps G51)
- [x] Row-views on the Discover rows (`RowImpressionTracker`, `rowsInView`): a row's view starts when at least half of it is on screen with its titles, and ends when it leaves, when its titles change, or when the rows stop showing (another screen, search results, the scanner's sheet over them, the app stopped). It carries every title id in order, the furthest poster at least half shown (Q16), when it started and how long it lasted (iOS keeps a view open through the background, ios-gaps G50)
- [x] `ImpressionBatcher` (app-wide, per-user): sends at 50 rows, 30 s after the first waits, when the Discover screen goes (leaving the tab) and when the app stops (`ProcessLifecycleOwner`, so whichever screen is up). A 404 switches it off until the next launch; any other failure sends the rows once more with the next batch, same event ids, then drops them; at most 200 wait (the server's batch limit; iOS retries forever, ios-gaps G4). Nothing is kept while signed out, and a change of session drops what's waiting
- [x] Endpoint + DTOs: `POST /v1/telemetry/impressions` (`TelemetryService`, Phase 1). The server answers 202 with no body, which the `Unit` endpoint takes as success
- [ ] Run the on-device tests (written; not run yet)
- [ ] Click through on the emulator against a scripted mock: scroll the rows, open a title, background the app, and check each batch's rows and headers
- [ ] Check against the dev API. It answers 404 until the server's impressions flag is turned on

**Done when:** impressions arrive server-side in batches with correct sources. Holds in the JVM tests against MockWebServer (sources, timings, depth, headers and body as the server parses them); the on-device, emulator and server checks are still to run.

**Tests:** 24 new JVM tests (354 total): `ImpressionBatcherTest` (timer, size and flush triggers; retry once with the same ids, then drop; the 200 cap; no burst of sends after a failure; 404 off for the launch; signed out; a change of session, including a batch failing after it; the request's headers and body), `RowImpressionsTest` (views starting, deepening and ending, refreshed titles, how much counts as shown, which rows are in view), leaving Discover in `SearchViewModelTest`, and the new headers in `AuthNetworkTest`. Written, not yet run: 2 on-device tests in `SearchScreensTest` (rows and furthest posters reported as the feed scrolls; none while covered or after a search), and the batcher in `DependencyGraphTest`'s per-user set.

**Not built:** `X-Flyk-Refresh-Generation` / `refreshGen` (optional; iOS doesn't send it, and the design doc would rather the server minted it); the registration-time headers (`X-Flyk-Locale`, `-Timezone`, `-Install-Source`, `-Referral-Code`), which iOS doesn't send either; impressions for search results, which the brief doesn't ask for.

---

## Backend follow-ups

From `backend-gaps.md` (2026-10-18), which goes to the backend owner: its section H lists these as H1–H5, and each task cites the item (Bn) that explains it. They cut across phases, so they're tracked here rather than reopening Phases 1–13. Nothing here needs the backend to change first, except H5.

- [ ] **H1 (B1): posters load only from `posterUrl`.** The backend removed `/v1/media/poster` (DEP-24); `posterUrl` is an absolute CDN URL or null, and the old route now answers 404. `posterRequestUrl` returns null for a null or empty `posterUrl` (no fallback), drop 404 from `POSTER_PENDING_CODES` (a CDN 403 for a poster not copied yet already ends on the placeholder), remove the `/media/poster` skip in `TelemetryInterceptor`, and update `PosterLoadingTest` and the image-client tests. Rewrite ios-gaps G25: the fallback's parameter no longer matters, since the route is gone; iOS should drop its fallback too
- [ ] **H2 (B2): never show a body that isn't the error envelope.** `ApiErrorMapper.httpError` passes a body without a `code` through as `serverMessage`, so the Devices screen can show `{"error":"…"}`. Pass null instead (log the body in debug builds if useful); every `serverMessage ?: …` caller (`AuthError`, `ProfileError`, the auth screens) then falls back to its own wording, and `Http.userMessage` to a status-based one. `map409`'s substring matching gets the message only from envelopes, which is where order 409s come from
- [ ] **H3 (B4): password rules on lost-password reset.** `AuthService.changeLostPassword` maps every 400 to `RecoveryTokenMissing` ("Missing recovery token — please restart"), but the backend checks the new password (8–128 characters, then a breach list, `400 password_breached`) before it spends the token. A 400 with a `serverCode` becomes an error carrying the server's message, shown on the password step so the user can pick another; a 400 without one stays `RecoveryTokenMissing`. `ForgotPasswordFlow` also checks the 128-character maximum (`canReset`)
- [ ] **H4 (B4): app wording for 429s outside sign-in.** The backend's 429 message is written for developers ("Too many requests. search allows 60 a minute; retry after the time in Retry-After."), and `ApiError.RateLimited.userMessage` prefers it, so search and every failed Discover row show it. `userMessage` uses the app's wording only; the sign-in screens, which already read `serverMessage` for their lockout messages, keep doing so
- [ ] **H5 (B5, B16): the scanned UPC on add. Waits on backend-gaps decision 12.** Carry the barcode from `BarcodeScanViewModel` through the title screen to the add sheet, and send it as `upc` on `AddMediaItemToLibraryPayload` for that title only. The backend then ties the copy to its release, counts the add as a vote for the barcode's title, and replaces the user's format (and a series' seasons) with the release's recorded ones. If built, decide how the add sheet handles a format the backend will override (the add's response shows the format that was kept)
- [ ] **Devices: label admin-portal sessions.** Read `SessionDTO.surface` (`CONSUMER` / `ADMIN`); an `ADMIN` session says it's the admin portal. Only admin accounts have them
- [ ] Update `backend-gaps.md` section H as these land

**Not changing:** the marketplace screens (B3) stay as built: their profile flags default off on the backend, and Android reads a missing flag as off, so they're hidden until the backend turns them on. The delivered-only dispute rule (B19) follows iOS unless backend-gaps decision 10 says otherwise.

**Done when:** H1–H4 and the Devices label hold in JVM tests against MockWebServer with the backend's real bodies (the bare `{"error": …}` maps from sessions, trusted devices and lost-password; the DEP-19 400 envelopes; the 429 envelope), and H5 is built or declined.

---

## Phase 14 — Hardening & release readiness

- [ ] Release build with R8: verify Moshi/Retrofit/Stripe/ML Kit keep rules; smoke-test the minified APK
- [ ] Trim dependencies: replace `material-icons-extended` with the icons actually used (debug APK is ~130 MB unminified today)
- [ ] App icon and splash screen from iOS `Assets.xcassets`
- [ ] Accessibility: content descriptions, 48dp touch targets, font scaling, TalkBack pass
- [ ] Tablet/large screen: max content widths, landscape
- [ ] Process death and config changes: `SavedStateHandle` for in-progress flows (MFA, recovery, forms)
- [ ] Check whether the signed-in shell's ViewModels are cleared on sign-out. Its NavController is dropped with the shell, and its back stack entries may keep their ViewModels until the activity dies. (Per-user data is safe either way: it lives in the stores that sign-out resets.)
- [ ] Offline / `NetworkUnavailable` UX consistent across screens
- [ ] Instrumented UI tests for critical paths (login + MFA, add to library, logout)
- [ ] CI: build + unit tests + lint on PRs
- [ ] Release signing, versioning, Play Console data-safety answers

**Done when:** a signed release build passes a full manual regression against the iOS feature inventory.

---

## Decisions & deviations

Changes from the blueprint, and choices it leaves open.

| # | Decision | Why | Status |
|---|---|---|---|
| D1 | Colors live in `object FlykColors` rather than top-level vals | Top-level `Canvas` / `Surface` vals collide with the Compose `Canvas()` / `Surface()` composables | Done |
| D2 | Token refresh uses an OkHttp `Authenticator` with a dedicated refresh client, not the §7.3 `runBlocking` interceptor | §7.3 references an un-injected `authApi`, calls `DeviceIdProvider.getDeviceId()` without a context, and would send the refresh through the same intercepted client | Done |
| D3 | Secure token storage: Android Keystore AES-GCM wrapper (`KeystoreSecureStore`) instead of `EncryptedSharedPreferences`; `security-crypto` dependency removed | `androidx.security:security-crypto` 1.1.0 deprecates EncryptedSharedPreferences. It sits behind the `SecureStore` interface, so it's a one-class swap if you'd rather keep ESP. | Done — **awaiting your confirmation** |
| D4 | Leave out `READ_PHONE_STATE` and `USE_FINGERPRINT` (Appendix D) | `ANDROID_ID` needs no permission; READ_PHONE_STATE triggers a runtime prompt and Play review. USE_FINGERPRINT is deprecated in favor of USE_BIOMETRIC. `CAMERA` / `USE_BIOMETRIC` get added in the phases that use them. | Done |
| D5 | Coil 3 (`io.coil-kt.coil3`) instead of Coil 2; `zxing:core` instead of `zxing-android-embedded` | Coil 3 is current. Only QR *generation* is needed; the embedded library is a scanner UI. | Done |
| D6 | Retrofit 3 / OkHttp 5 | Current stable versions | Done |
| D7 | String routes as in §4.2 | Follows the blueprint. Navigation 2.10 type-safe routes are an option if argument handling gets painful. | Planned (P3) |
| D8 | Package / applicationId `com.flykpicks.android` (replaced the template's `com.example.flick_picks_android`); Gradle root project name left as `Flick-Picks-Android` | Matches blueprint §2 | Done |
| D9 | API base URL per build type from `local.properties` / env; cleartext only in debug | Mirrors the iOS Debug/Release xcconfigs without allowing HTTP in release | Done |
| D10 | Kotlin camelCase properties + `@Json(name = …)` for snake_case JSON keys | Idiomatic Kotlin; the blueprint copies raw JSON names into properties | Done |
| D11 | AGP 9 built-in Kotlin: never apply `org.jetbrains.kotlin.android` in a module; KGP is pinned through the root build file | AGP 9 compiles Kotlin itself and errors if the plugin is applied | Done |
| D12 | Display font = platform serif | iOS uses the system serif (`design: .serif`), not a custom face; the blueprint suggests Playfair Display / Libre Baskerville. Swapping is one line in `Type.kt`. | Done |
| D13 | Light-only color scheme | Blueprint §3.7. Confirm iOS has no dark mode. | Done |
| D14 | A failed token refresh ends the session only when the server *rejects* it (4xx). Offline, 5xx or an unreadable body keep the session and surface the original 401. | iOS logs the user out on any refresh error, including offline (ios-gaps G2) | Done |
| D15 | Where iOS has an outright bug, Android does what iOS evidently intends: 429 → `OTPLocked` / `SmsResendRateLimited` (G1), lenient search (G15), empty-body-tolerant recovery calls (G14), logout clears tokens even when the server call fails. Display-level quirks (G11 fallbacks, G12 message matching) are kept for parity. | Keeps the apps consistent for users without copying crashes or dead code | Done |
| D16 | Wire DTOs keep server enums as `String` with computed enum accessors (as iOS does), except `PublicNameSource` | An unknown server value can never fail a whole response | Done |
| D17 | Components iOS defines but never uses aren't ported: `DecoFrame`, `DecoSelectorButton`, `PosterHeaderView`, `DecoTitle`, `LibraryFilterSelector`, `LibraryMediaCard`, `SearchMediaCard` | No iOS screen references them, so there's nothing to match; add one if a later phase needs it | Done |
| D18 | `TopBand` = status-bar inset + 28dp of navy; content starts 52dp below the status bar (`TopBandDefaults`) | iOS draws a fixed 84pt from the screen top, which covers the wordmark on short status bars (ios-gaps G19). 28dp matches what current iPhones show. | Done |
| D19 | Images: Coil 3 with `PosterNetworkClient` (iOS 202/404 retries, 204 = no poster) on an OkHttp client that shares the base pool, sends the token only to the API origin and refreshes on 401. Coil's memory + disk caches. | iOS sends the token to any poster host (G17) and caches in memory only; failures and pending posters are never cached | Done |
| D20 | Material's surface-container colors set to the creams | Defaults are lavender-tinted and leaked into menus; dialogs and sheets use them too | Done |
| D21 | Routes differ from §4.2 where iOS differs: `library/detail/{titleId}` (iOS keys detail by title) plus a TV-season child; Change Password and File Dispute are screens; MFA setup takes no method; no Trusted Devices route (iOS shows them inside Active Sessions); File Dispute is `profile/file_dispute` so it can't match `profile/disputes/{disputeId}` | Routes mirror the iOS navigation | Done |
| D22 | Pushed screens use one inline `DecoTopBar` (back arrow, centered title on cream) | iOS shows large titles on a few profile screens; one bar keeps Android consistent. Revisit per screen if needed. | Done |
| D23 | Tab bar as iOS configures it: ink background, brass-25% top hairline, brass selected / brass-45% unselected, label "Discover", 49dp. Signing in always starts on Library. | §4.3's navy/cream bar and "Search" label aren't what iOS does. iOS keeps the last tab across sign-out (ios-gaps G20). | Done |
| D24 | `AuthViewModel` holds app-wide auth (login, MFA, logout, session). Registration, password recovery and the MFA reset request have their own ViewModels instead of §9.1's pass-through methods. | Each flow's state survives rotation and dies with its screen; iOS keeps that state in the views | Done |
| D25 | Auth UX follows iOS where the plan or blueprint differ: countdowns read "Try again in Ns" (not X:XX); no resend on the recovery code step (go back a step instead); the MFA reset sheet shows any error, not only 429 | iOS behavior | Done |
| D26 | `-Pflyk.apiBaseUrl.debug=…` (and the other `flyk.*` keys) override `local.properties` for one build | Lets a build target a local mock or another server without editing `local.properties` | Done |
| D27 | The library detail screens and the edit sheet use iOS's grouped-list colors (gray page, white cards) at their light-mode values: `FlykColors.GroupedBackground` / `GroupedCard` / `GroupedSeparator` | That is what those iOS screens show; they don't use the Deco creams (and break in dark mode, ios-gaps G28). Three tokens in `Color.kt` if you'd rather have creams. | Done — **awaiting your confirmation** |
| D28 | The library lives in a `@Singleton LibraryStore`, not only in §9.2's `LibraryViewModel`. `LibraryViewModel` and `LibraryItemDetailViewModel` hold what belongs to a screen; the season screen shares the title screen's ViewModel | The Library tab's three screens and the Discover tab all read and change the same list (iOS `LibraryStore` is app-wide too). The season screen needs the seasons the title screen fetched, and fetching them again would count a second detail view on the backend | Done |
| D29 | Edits and removals show at once as pending edits laid over the server's last list; a failure drops the edit. Requests run in the application scope. `updateItem` is optimistic too (iOS waits for the server on an edit) | A saved copy of the list to restore can bring back stale data when a load or another change lands in between. A screen closing mid-request can't leave a change half applied | Done |
| D30 | Library behavior follows what iOS intends where its code falls short: the filter filters (G22); loads wait for genres (G23); an empty season list is the whole series (G24); one of loading / error / empty shows (G26); a screen closes when its title is gone (G27); no developer notes on the season screen (G29); "Add All Seasons" reports failure (G30). Kept as on iOS: one poster per copy (G31), no "Remove" on a whole-series copy (G32), "See All" (G18) | Same rule as D15 | Done |
| D31 | `MainScaffold` takes the tab graphs as a parameter; pushes and pops in the Library graph act only for the screen on top | The shell's tests run it over stand-in screens now that the Library's need Hilt and a server. A screen still animating out can't push or pop a second time | Done |
| D32 | Discover's state is split three ways: the rows in a `@Singleton RecommendationsStore` (§9.4's `RecommendationsViewModel`), the last search's results in a `@Singleton SearchStore`, and the query and has-searched flag in `SearchViewModel`, scoped to the Discover screen. The detail route carries the title id and its row's `X-Flyk-Source`; the detail screen finds the title in the two stores, or, after process death, uses the attribution call's answer | The Library tab starts the rows loading and library changes mark them stale while Discover isn't showing. Leaving the tab pops the Discover screen, so iOS's reset-on-leave is simply the ViewModel ending (it clears the results). Passing ids, not the title, keeps routes short and survives process death | Done |
| D33 | Discover follows iOS where the blueprint differs: all eight rows always shown, with iOS's titles and order; stale rows reload at once; the detail screen as iOS draws it (no season list, poster header or rating chips); the add sheet's menus, season picking and one copy per format and condition. Android adds: an "In Your Library" chip on the detail screen (iOS gives no sign); a failed search shows its error (G5); a change during the first load re-asks the affected rows (G35); a partly failed add doesn't add the saved seasons twice (G34); the format menu shows display names (G33). Not ported: the barcode button until Phase 12, and the "Based on what's trending" caption, which iOS never shows | Same rule as D15 / D30; the chip is the plan's "already in library" state, kept small because owning a second copy is normal | Done |
| D34 | The detail screen's attribution call (`GET /v1/media/{id}`) runs in the application scope, not the screen's | iOS fires it as an unstructured task, so backing out at once still lets the backend count the view | Done |
| D35 | Profile follows iOS where the blueprint differs: the header shows the public name, role chips and tier (not display name, email, member since); "Appearance" is an inert row, with no screen; the profile is fetched only while the header flag is on; membership isn't cached. Help & Support sits on the canvas with Deco cards, which iOS's `.background(DecoTheme.canvas)` intends (its List hides it). Android adds: Log Out asks first (blueprint); the last name can be edited; a refused edit keeps the sheet open and says why (G38); photos are re-encoded as JPEG before upload (G37); "Report a Bug" opens an email to support (G39); "Profile unavailable" has Try Again | Same rule as D15 / D30; the backend has no bug-report endpoint, and an email is the honest version of a form that sends nothing | Done |
| D36 | The profile lives in a `@Singleton ProfileStore` (in the per-user set), not only §9.5's `ProfileViewModel`, which holds the menu, the edit sheet and the avatar change. Its cache is shown only for the session's user id, deleted on a change of session, and left out of backups. Edits run in the application scope; a load that started before an edit can't put the old profile back | iOS `ProfileStore` is app-wide too, and Phase 9's Membership screen reads the same membership. A per-user reset needs a singleton (D28, D32) | Done |
| D37 | Security, Change Password and Devices are white grouped cards on the canvas under the inline bar; Two-Factor setup keeps iOS's textile, band and Deco cards, with a Back on the band | What iOS shows: inset grouped lists over `DecoTheme.canvas`, and a setup screen that hides its navigation bar (so has no visible back) | Done |
| D38 | MFA errors are mapped by the backend's codes (its MFA-10 table), with wording for each; codes not meant for users read as a generic failure. A 401 refreshes the token only for the auth filter's codes or none; one the endpoint answered is returned as is | The backend's codes and statuses changed under iOS and Phase 1 (ios-gaps G41), and its MFA messages are the bare codes. Resending a wrong code counts twice towards the lockout (G40) | Done |
| D39 | Security follows iOS's screens, doing what it intends: regenerating the authenticator asks for a code from the new secret (G44); revoke-all keeps this device's trust (G42); deletion signs out locally (G43); the setup prompt shows whenever no method is on and doesn't promise email (G45); SMS setup has "Change", waits from the first send, and setup closes after the codes (G47); Devices shows local dates (G46). Android adds: row actions in a menu instead of swipe actions; secrets kept out of screenshots; copied codes marked sensitive | Same rule as D15 / D30; swipe actions are hidden on Android | Done |
| D40 | The barcode flow follows iOS where the blueprint differs: a sheet whose steps are iOS's (found, form, matching, confirm), not §14's toast for an unknown title; a failed lookup goes to the form, as iOS intends. It's a full-height sheet over Discover rather than a destination, because, like iOS's sheet, it covers the tab bar. The lookup reads the title from DEP-16's envelope (`item`); a server still answering the bare title reads as "unknown", and the form's submission then returns the mapped title. The scanned title is handed to the detail screen through `SearchStore`, so it shows at once (after process death it's fetched, as for any Discover title). Android adds: the camera-access messages and Settings link (G48); a haptic and an aiming frame (blueprint); digits-only year and season. Kept as on iOS: Blu-Ray is the default format and always sent (G49); no voting or flagging (G13) | Same rule as D15 / D30; the envelope is the backend's current contract (spec EP-029a, "breaking change 2026-10-14") | Done |
| D41 | Impressions follow the backend's brief where iOS differs: a view ends when the app stops or the scanner covers the rows, and restarts on return (G50); a row counts once half of it is on screen with its titles, a poster once half of it is (iOS: when it's first drawn); every title id is sent (G52); a batch is retried once, then dropped, at most 200 waiting (G4); platform and app version headers (G51). Flushes on the app stopping and on leaving the Discover tab; not on each detail opened, where iOS's `onDisappear` flushes (the server allows 20 batches a minute per session and drops the rest unseen). Nothing is recorded while signed out, and a change of session drops what's waiting (rows belong to the account that saw them). Kept as on iOS: one session id per launch (Q15); depth is the furthest poster shown, so an unscrolled row reads 1 or 2 by screen width rather than 0 (Q16); timestamps to the second | The brief is the server's contract, and these are the cases where iOS's numbers come out wrong; the rest keeps the two platforms' numbers comparable | Done |
| D42 | Payments, addresses and membership follow iOS where the blueprint differs: failures inline, not as toasts; no "Set as default" toggle in the address form (the list's menu does it); Membership keeps iOS's caption that billing isn't enforced. Left out because the backend has no endpoints: Payouts (G53) and billing history. Android adds: row menus instead of swipe and context menus (D39); confirmations before removing a card or address; "Card saved"; "Resume Plan" on a cancelled plan (G54); the date a cancelled plan ends (blueprint); formatted dates (iOS shows `2026-11-15`); a spinner only on the tier being changed (iOS spins them all). Plan changes go through `ProfileStore` (D36) | Same rule as D15 / D30; showing a section whose endpoint doesn't exist is what broke iOS's wallet | Done |
| D43 | Orders and disputes use the backend's values. **Since backend DEC-17 (2026-10-31) those are the enum names, as for every other enum:** an order's type is `SALE` / `RENTAL` when listed, filtered and created; statuses are the `OrderStatus` names, and every one can be filtered on; formats are the format names (still matched case-insensitively). Dispute reasons, statuses and resolutions are their names too. (Before, order values were lowercase, with `pending`, `confirmed` and a `purchase` filter, and dispute values camelCase.) Fields the server leaves null are optional: an order's title, format and condition, a timeline step's date, a dispute's description and order snapshot. A rental's fields are read from the top level. A missing order or dispute (404, or the spec's 403) reads "no longer available"; filing's 400, 404 and 409 get their own messages instead of the server's text | The backend's values aren't iOS's or Phase 1's (ios-gaps G55, G56); same approach as D38 | Done |
| D44 | Orders and disputes follow iOS where the blueprint differs: Purchases / Rentals only (no All, no status chips); iOS's order detail sections, not a poster header; File a Dispute is a screen with iOS's steps, for delivered orders only (Q5). Dispute status filters are chips, since iOS's six-way segmented control doesn't fit a phone. Left out, because the backend has no routes for them: Extend Rental, Send Message, Escalate and Accept Resolution (G58), so a dispute is read-only. Android adds: "File Dispute" on a delivered order opens the form for that order, and a filed dispute opens in the form's place (G57); a failed page says so with Try Again, and a tab switch drops the old tab's answer (G59); pull to refresh on Disputes; a dispute's desired resolution and resolved date; "Untitled item" for orders without a title; the tab and filter survive process death; a confirmation when the tracking number is copied, before Android 13 (which confirms copies itself) | Same rule as D15 / D30 / D42 | Done |
| D45 | Paging is one `PagedList` (Appendix B's `PaginatedListState` plus its loader), shared by the order list, the dispute list and File a Dispute's picker: 1-based pages, one load at a time, starting over drops the answer in flight, items unique by id. Filing goes through a `@Singleton DisputeFilings`, which runs it in the application scope and counts filings so a dispute list on the back stack refreshes | iOS repeats its paging in each view, with the problems in G59; a lazy list can't show one key twice. The server takes a second dispute on an order (G60), so a filing cut short by leaving the screen and then tried again would file twice | Done |
| D46 | The seller dashboard, insights and notifications follow iOS's screens, doing what they intend: optional review fields, formatted dates, "—" for no rating, the revenue's period (G65); a master switch that stays where it's put (G61). Collection Insights shows the most valuable copies where iOS has "Rarest Items", and says how much of the library its estimate covers | Same rule as D15 / D30 / D42 | Done |
| D47 | Collection Insights is worked out from the library on the device; Invite Friends isn't offered at all | The backend has neither endpoint. Insights' flag is on by default, and the library has every number it needs, which is what the iOS repo's own EXP-009 prefers. Referrals have no client-side stand-in, so the row goes, as Payouts did (D42) | Done |
| D48 | Notification changes go through a `@Singleton NotificationPreferencesStore` (per-user): shown at once over the server's last answer, sent in the application scope, and a refusal puts back only that change. Since CLI-50 they go at once, not one at a time: each request is numbered, an answer is taken whole only if no later-sent request has been answered, and an older answer confirms only its own switch. A load is taken only if nothing sent after it has been answered | The server now changes only the flag sent (backend-gaps B24 fixed), so the queue is no longer needed; the numbering keeps a slow older answer from showing over a newer one, which iOS can still do | Done |

## Open questions

Resolve these from the iOS source and supporting docs (check `docs/OPEN_QUESTIONS.md` first), or ask the backend. Record answers here.

| # | Question | Needed in | Answer |
|---|---|---|---|
| Q1 | `AddLibraryItemRequest`, `RemoveLibraryItemRequest`, `UpdateLibraryItemRequest`, `UpdateSeasonsRequest` are used in §7.4 but never defined | P1 | `{mediaItemFlyksID, format, condition, ownedSeasons?, selectAllSeasons}`, `{mediaInventoryItemID}`, `{mediaInventoryItemID, format, condition}`, `{mediaInventoryItemID, ownedSeasons?, selectAllSeasons}` (iOS `LibraryService`) ✅ |
| Q2 | JSON raw values for `PublicNameSource`, `MFAMethod`; server date formats | P1 | `PublicNameSource`: `DISPLAY_NAME` / `FIRST_NAME`. `MFAMethod`: `sms` / `totp` / `email` (compared case-insensitively). Dates: ISO-8601 strings, with or without fractional seconds. All other enums are SCREAMING_SNAKE. ✅ |
| Q3 | §16 lists seller dashboard, collection insights and referral endpoints that §7.4 has no interface for; `ListingDTO` has no endpoint | P1 | All three exist (`/v1/users/me/seller/dashboard`, `/collection/insights`, `/referral`, in iOS `ServiceLocator`). `ListingDTO` is unused on iOS too. ✅ |
| Q4 | `accountRecoveryEnabled` gates a Login-screen link, but flags are fetched after auth. Is `/v1/feature-flags` callable unauthenticated, or does the cached value apply? | P4 | Flags require auth. ~~iOS loads the cached flags at startup, so the Login link uses the last-known value (default off).~~ 2026-12-22 (CLI-42): the flag is gone in both apps and the link is always shown, since a signed-out user can't fetch flags and the server never defined this one. ✅ |
| Q5 | Screens referenced but not specified: LibraryItemDetail, HelpSupport, Appearance, `DecoFrame`, ChangePassword/DeleteAccount dialogs, FileDisputeSheet and the `canDispute` rule | P2, P5, P7, P8, P10 | `DecoFrame`: unused on iOS, not ported (D17). LibraryItemDetail (and the season screen it pushes): ported from the iOS views in Phase 5. HelpSupport: ported from iOS `HelpSupportView` in Phase 7 (D35). Appearance: iOS has no screen, only an inert row (D35). Change Password (a screen, D21) and the Delete Account dialog: ported from iOS `ChangePasswordView` and `SecurityView` in Phase 8. FileDisputeSheet: a screen (D21), ported from iOS `FileDisputeView` in Phase 10: order, reason, a description of 20+ characters, desired resolution. `canDispute`: the order is delivered, iOS's own rule ("Only delivered orders can be disputed"); the backend takes a dispute on any of the buyer's orders ✅ |
| Q6 | Which endpoint provides `SeasonSummaryDTO` for TV details? | P6 | `GET /v1/media/tv/{flyksId}/seasons` (bare array) ✅ |
| Q7 | Endpoint and payload for submitting impression batches | P13 | `POST /v1/telemetry/impressions {rows:[{eventId, source, clientTs, itemIds≤20, scrollDepth, dwellMs?}]}`; 404 = flag off ✅ |
| Q8 | Barcode lookup: dedicated endpoint, or search with the raw code? | P12 | `GET /v1/search/barcode?upc=` with the raw scanner string (404 = unknown) + `POST /v1/media/submissions`. Both shipped (DEP-12); since DEP-16 (2026-10-14) the lookup answers `{item, status, votes, votesAgainst, alternatives, yourVote}` ✅ |
| Q9 | Email verification: deep link / App Links domain and format? | P4 | None, matching iOS (no URL scheme, Universal Links or associated domains). The link opens wherever the backend's email points; the user then signs in. App Links can come later alongside iOS Universal Links (needs a link format + `assetlinks.json`). ✅ |
| Q10 | `androidx.biometric` is in the stack, but no feature uses it. What does iOS do with biometrics? | P8 | Nothing: no LocalAuthentication anywhere in the iOS app. The dependency is removed; nothing to port ✅ |
| Q11 | Push notifications: there's a preferences screen but no FCM in the stack. Is push in scope? | P11 | Yes, since the backend's DEC-11 (APNs + FCM, EP-084 to EP-087). Built in CLI-50 to match iOS CLI-17: FCM token registration, channels, `POST_NOTIFICATIONS` from the settings screen, the test push. Delivery waits on the Firebase project and its config file (backend OPS-25). Before DEC-11 the answer was no: the backend had no push service (ios-gaps G66) ✅ |
| Q12 | Membership tiers (price, features): from the API or hard-coded? | P9 | Hard-coded on the client (`MembershipTierInfo.allTiers`) ✅ |
| Q13 | The MFA challenge subtitle depends on the method, but the login response has no method field | P4 | It doesn't on iOS: one subtitle ("Enter the code from your authenticator app, the SMS we sent, or a backup code.") and one free-text field; the server works out the code type. The blueprint's 6-digit numeric auto-submit field would block backup codes. ✅ |
| Q14 | When is the backup-codes-remaining alert shown (threshold)? | P4 | No threshold: after every backup-code sign-in (the server sends `backupCodesRemaining` only then). Title "Backup Code Used"; messages for 0 / 1–2 / 3+ from iOS `BackupCodeAlertContext`; "Go to Security" at ≤ 2 switches to the Profile tab. ✅ |
| Q15 | Telemetry session: the backend's brief says one id per "app session (foreground run)" and asks iOS whether that's the right boundary (its §9 Q2); iOS uses one per launch, and Android does the same. Should both apps start a new session after some time in the background? | P13 | Open (backend + iOS). Kept per launch so the platforms count sessions alike |
| Q16 | Impression `scrollDepth`: the brief says an unscrolled row is `0`, and also that depth answers "did they see item 15?". iOS sends the furthest poster drawn (about 2 on a phone before scrolling); Android sends the furthest poster at least half shown. Which does the analysis expect? | P13 | Open (backend). Android stays close to iOS (furthest poster shown) until answered |

---

## Working notes

**Build & test**
```sh
./gradlew assembleDebug testDebugUnitTest      # every phase's gate
./gradlew installDebug                         # to a running emulator/device
```

**Environment config** (`local.properties`, gitignored; CI uses the env var names)

| Key | Env var | Default |
|---|---|---|
| `flyk.apiBaseUrl.debug` | `FLYK_API_BASE_URL_DEBUG` | `http://10.0.2.2:8080` (host machine from the emulator) |
| `flyk.apiBaseUrl.release` | `FLYK_API_BASE_URL_RELEASE` | `https://api.flykpicks.com` |
| `flyk.stripePublishableKey` | `FLYK_STRIPE_PUBLISHABLE_KEY` | empty (payments disabled) |

Any key can also be passed as a Gradle property for one build, which wins over `local.properties`:
`./gradlew installDebug -Pflyk.apiBaseUrl.debug=http://localhost:8090` (with `adb reverse tcp:8090 tcp:8090`, since the emulator couldn't reach a host server on `10.0.2.2`).

**Known noise**
- `hiltJavaCompileDebug` prints "Kapt support in Moshi Kotlin Code Gen is deprecated". Moshi codegen *does* run through KSP; Hilt's aggregating javac step just sees Moshi's legacy processor on its path. Harmless.
- `stripDebugDebugSymbols` "Unable to strip…" for ML Kit / CameraX native libraries. Expected for prebuilt `.so` files.

## Changelog

- **2026-10-31**: Backend DEC-17: order and dispute values are now the backend's enum names, in and out (`SALE`, `PENDING_PAYMENT`, `UNDER_REVIEW`, `NOT_AS_DESCRIBED`, `FULL_REFUND`, `FOUR_K_ULTRA_HD`, …), so the enums' `raw` values are the names. `OrderType.filterValue` is gone: the list filters by `SALE` / `RENTAL`, and creating an order sends `SALE` for a purchase. Fixtures and previews follow. D43 updated. 452 JVM tests pass; the on-device tests compile, not run.
- **2026-10-18**: `backend-gaps.md` finished, for the backend owner. Every route Android calls was diffed against the backend's controllers, with parameters, body fields and enum spellings: all match apart from the known missing routes. Most items were checked in the backend code. New: a rejected password on lost-password reset reads as a bad link, 429s show the server's developer text, no order can ever be disputed (orders never reach delivered), and no client can list or buy. Added [Backend follow-ups](#backend-follow-ups) (H1–H5); the scanned UPC on add (H5) waits on the backend.
- **2026-10-17**: Phase 11 built: Seller Dashboard, Collection Insights (worked out from the library: the backend has no insights endpoint, though its flag is on by default) and Notifications, its changes sent one at a time. Invite Friends isn't offered (no referral endpoint). No FCM (Q11: nothing on the backend sends). Every route now has its real screen; `CenteredSpinner` and `QuietNotice` moved to the shared components. 23 JVM tests. Written, not yet run: 3 on-device tests and an emulator click-through. New iOS gaps G61–G66; G63 is the serious one (a row everyone sees that always fails).
- **2026-10-17**: Phase 10 built: Orders & Rentals, Order Detail, Disputes, Dispute Detail and File a Dispute, on a shared `PagedList`. The backend source showed its order values are lowercase and its dispute values camelCase, which iOS (and Phase 1) didn't use, so iOS's order history and dispute filing can never work (G55, G56). The backend has no routes to extend a rental or to message on, accept or escalate a dispute, so those are left out (G58). 38 JVM tests. Written, not yet run: 8 on-device tests and an emulator click-through. New iOS gaps G55–G60; G60 is the backend's (no sort order, duplicate disputes accepted, a lost write answering 201). `MainNavigationTest` uses its own Profile stand-ins again.
- **2026-10-16**: Phase 9 built: Payment Wallet (cards, Stripe's sheet for adding one, default, removal), Addresses (list and form, per-user `AddressStore`), Membership (plans, change, cancel, resume) through `ProfileStore`. The backend has no payout or billing-history endpoints, so both are left out; iOS's payout call breaks its whole wallet (G53). Stripe failures no longer show Stripe's raw message. `SecurityPage` became the shared `GroupedPage`. 37 JVM tests. Written, not yet run: 5 on-device tests, an emulator click-through, and a Stripe test card (no keys configured). New iOS gaps G53–G54.
- **2026-10-16**: Phase 13 built: row-views on the Discover rows, batched to `/v1/telemetry/impressions`, flushed when the app stops and when leaving Discover; platform and app version headers. Built to the backend's client brief, which iOS misses in places: rows stay "in view" through the background, ids are cut to 20, retries never stop. 24 JVM tests. Written, not yet run: 2 on-device tests and an emulator click-through. Open with the backend: the session boundary (Q15) and what depth an unscrolled row has (Q16). New iOS gaps G50–G52.
- **2026-10-16**: Phase 12 built: the barcode button, camera scanning (CameraX + ML Kit) with its permission paths, and iOS's flow for found and unknown discs, against the live endpoints. The backend source showed both endpoints shipped and the lookup's answer changed shape on 2026-10-14 (DEP-16), which iOS's dormant code doesn't handle. 23 JVM tests. Written, not yet run: 18 on-device tests and an emulator click-through. Not built: DEP-16's voting and flagging. New iOS gaps G48–G49; G13 rewritten (now High) and G36 extended.
- **2026-10-15**: Phase 8 built: Security, Change Password, Two-Factor setup (SMS and authenticator, QR via ZXing), disabling methods, backup codes shown once behind `FLAG_SECURE`, Devices (sessions and trusted devices), account deletion. The backend source showed its MFA error codes had changed under iOS and Phase 1: they are mapped by code now, and endpoint 401s are no longer refreshed and resent. 43 JVM tests. Written but not run, paused at your request: 13 on-device tests and the emulator click-through. `androidx.biometric` removed (Q10). New iOS gaps G40–G47; G44 is the serious one (a regenerated authenticator never takes effect).
- **2026-10-15**: Phase 7 built: `ProfileStore` with a per-user cache, the flag-driven Profile screen, Edit Profile, avatar upload (re-encoded to JPEG) and removal, Help & Support. 31 JVM tests. Written but not yet run, paused at your request: 15 on-device tests and the emulator click-through against a scripted mock. Phase 2's component gallery is no longer reachable in the app (its `@Preview` remains). New iOS gaps G37–G39.
- **2026-10-14**: Phase 6 built: Discover's eight rows with their staleness rules, search, the title screen and the add sheet (per-season copies). 38 JVM + 12 on-device tests; every flow clicked through on the emulator against a scripted mock (row failure and retry, failed search, partly failed add, pull to refresh, leaving the tab, process death on a detail screen), with each request's `X-Flyk-Source` checked. Pending, with Phases 4–5: a run against the dev API, which can't be reached. New iOS gaps G33–G36; G5 corrected (iOS never shows the search error).
- **2026-10-10**: Phase 5 built: `LibraryStore` with paging, optimistic edit / remove and per-account reset; the Library, title and season screens and the edit sheet. 60 JVM + 13 on-device tests; every flow clicked through on the emulator against a scripted mock (two accounts, forced failures, 25 titles over three pages). Paging and payloads checked against the backend source. Pending, with Phase 4: a run against the dev API. New iOS gaps G22–G32; G16 confirmed (the server pages at 20).
- **2026-10-08**: Phase 4 built: real Login, MFA challenge and reset, registration, password recovery, logout, cached feature flags. 36 JVM + 2 on-device tests; every flow clicked through on the emulator against a scripted mock. Pending: a run against the dev API, which was down.
- **2026-10-08**: Phase 3 complete. Auth gate, tabbed shell with per-tab back stacks (Discover resets, as on iOS), placeholder screens for every route, overlays, force logout, per-surface system bar icons. 6 JVM + 7 on-device tests; AndroidX Test bumped for API 37.
- **2026-10-08**: Phase 2 complete. Design system ported from the iOS components (the blueprint's visuals were off in many places); poster loading with the iOS backfill retries; component gallery on launch. 14 new tests (91). New iOS gaps G17–G19.
- **2026-10-08**: Phase 4 questions answered from the iOS source: Q9 (no in-app verification link, as iOS), Q13 (one free-text MFA field), Q14 (alert after every backup-code sign-in).
- **2026-10-07**: Phase 1 complete. Full model/network/storage layer ported from the iOS source (the blueprint was wrong on several wire formats); 77 unit + 3 instrumented test classes. iOS gaps recorded in `ios-gaps.md` (G1–G16).
- **2026-10-07**: Phase 0 complete. Project converted to Kotlin/Compose/Hilt, full dependency set resolved, theme tokens in place, app launches on the API 37 emulator.
