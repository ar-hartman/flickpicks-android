# FlykPicks iOS — Gaps Found During the Android Port

Issues found in the iOS app while reading its source for the Android port. Each one is verified against the code; references are relative to `../../iOS/FlykPicks-iOS/FlykPicks-iOS/`. The Android port avoids or handles these as noted, so the two apps will behave differently on these points until iOS is fixed.

New findings get appended as the port continues (the phase that found each one is noted).

Severity: **High** — user-visible failure in normal use · **Medium** — wrong behavior in a plausible scenario · **Low** — inconsistency, fragility, hygiene · **Backend** — needs a server change

## Summary

| # | Sev | Gap | Found in |
|---|---|---|---|
| [G2](#g2-network-failure-during-token-refresh-logs-the-user-out) | High | A network failure during token refresh logs the user out | P1 |
| [G16](#g16-library-fetch-reads-only-the-first-page) | High | The library shows only the first 20 titles | P1 |
| [G22](#g22-the-library-search-field-filters-nothing) | High | The Library's search field filters nothing | P5 |
| [G37](#g37-most-photos-cant-become-an-avatar) | High | Most photos can't become an avatar: HEIC and files over 5 MB are refused, silently | P7 |
| [G44](#g44-regenerating-the-authenticator-never-takes-effect) | High | Regenerating the authenticator never takes effect, though the app says the old code "will stop working" | P8 |
| [G53](#g53-the-payment-wallet-never-loads) | High | The Payment Wallet never loads: it waits on a payout endpoint the backend doesn't have | P9 |
| [G13](#g13-barcode-lookup-and-submission-are-stubbed) | High | Barcode scanning never finds a title: lookup and submission are still stubbed, though the backend has shipped them | P1, P12 |
| [G55](#g55-orders--rentals-never-loads) | High | Orders & Rentals never loads: its filter is refused, and an order without a title can't be read | P10 |
| [G56](#g56-a-dispute-can-never-be-filed) | High | A dispute can never be filed, and every dispute's reason reads "Other" | P10 |
| [G63](#g63-collection-insights-never-loads) | High | Collection Insights, on for everyone by default, never loads: the backend has no insights endpoint | P11 |
| [G1](#g1-429-specific-error-branches-are-unreachable) | Medium | 429-specific error branches never run | P1 |
| [G3](#g3-session-survives-app-reinstall) | Medium | Session survives an app reinstall | P1 |
| [G23](#g23-a-slow-genre-fetch-files-the-whole-library-under-) | Medium | A slow or failed genre fetch files the whole library under "—" | P5 |
| [G25](#g25-poster-fallback-url-uses-a-parameter-the-server-rejects) | Medium | Titles without a `posterUrl` never get a poster: the fallback URL uses the wrong parameter | P5 |
| [G27](#g27-removing-a-series-last-copy-leaves-an-endless-spinner) | Medium | Removing a series' last copy from the season screen leaves an endless spinner | P5 |
| [G28](#g28-library-detail-screens-are-unreadable-in-dark-mode) | Medium | Library detail screens and the edit sheet are unreadable in dark mode | P5 |
| [G4](#g4-impression-retry-queue-grows-without-bound) | Medium | Impression retry queue grows without bound while offline | P1 |
| [G50](#g50-row-views-are-timed-from-the-wrong-moments) | Medium | A row left on screen while the app is in the background reports the whole absence as viewing time, or is never reported | P13 |
| [G34](#g34-retrying-a-partly-failed-add-duplicates-seasons) | Medium | Retrying a partly failed season add adds the saved seasons again | P6 |
| [G5](#g5-a-failed-search-reads-no-results-found) | Medium | A failed search reads "No results found" | P1, P6 |
| [G17](#g17-poster-requests-send-the-bearer-token-to-any-host) | Medium | Poster requests send the bearer token to any host, CDN included | P2 |
| [G21](#g21-the-previous-accounts-data-survives-sign-out) | Medium | The previous account's profile and recommendations show after someone else signs in | P4 |
| [G38](#g38-profile-errors-are-never-shown) | Medium | Profile errors are never shown: a refused edit closes the sheet as if saved | P7 |
| [G39](#g39-report-a-bug-sends-nothing) | Medium | "Report a Bug" says it was submitted but sends nothing | P7 |
| [G40](#g40-a-wrong-code-or-password-is-sent-twice) | Medium | A wrong MFA code or password is sent twice, and counts twice towards the lockout | P8 |
| [G41](#g41-mfa-errors-show-raw-codes-and-take-the-wrong-branch) | Medium | MFA errors show raw codes ("invalid_password") and take the wrong branch | P8 |
| [G57](#g57-file-dispute-on-an-order-does-nothing) | Medium | "File Dispute" on an order does nothing | P10 |
| [G58](#g58-extend-rental-and-the-dispute-actions-call-routes-the-backend-doesnt-have) | Medium | Extend Rental, Send Message, Escalate and Accept Resolution call routes the backend doesn't have | P10 |
| [G61](#g61-turning-push-notifications-off-turns-them-back-on) | Medium | Turning push notifications off turns them all back on | P11 |
| [G62](#g62-several-notification-changes-at-once-can-undo-each-other) | Medium | Several notification changes at once can undo each other, on screen and on the server | P11 |
| [G6](#g6-cancelled-requests-reported-as-no-internet-connection) | Low | Cancelled requests are reported as "No internet connection" | P1 |
| [G7](#g7-multipart-uploads-skip-telemetry-headers) | Low | Multipart uploads skip the telemetry headers | P1 |
| [G8](#g8-placeholder-keychain-service-name) | Low | Placeholder keychain service name `com.yourcompany.flickpicks` | P1 |
| [G9](#g9-tokenstoresave-is-not-atomic) | Low | `TokenStore.save` is not atomic | P1 |
| [G10](#g10-decode-logging-runs-in-release-builds) | Low | Decode logging runs in release builds | P1 |
| [G11](#g11-silent-fallbacks-misrepresent-unknown-values) | Low | Silent fallbacks show unknown values as "Free" / "New" | P1 |
| [G15](#g15-search-fails-entirely-on-one-malformed-result) | Low | Search fails entirely on one malformed result | P1 |
| [G14](#g14-changelostpassword-requires-a-response-body) | Low | `changeLostPassword` treats an empty 2xx as failure | P1 |
| [G19](#g19-topband-covers-the-wordmark-on-iphones-with-a-short-status-bar) | Low | TopBand covers the wordmark on iPhones with a short status bar | P2 |
| [G18](#g18-see-all-looks-tappable-but-does-nothing) | Low | "See All" on genre rows looks tappable but does nothing | P2 |
| [G20](#g20-signing-in-lands-on-the-tab-the-last-session-left-off) | Low | Signing in lands on whatever tab the last session left off on | P3 |
| [G24](#g24-an-empty-season-list-is-read-as-owning-no-seasons) | Low | An empty season list is read as "owns no seasons" instead of the whole series | P5 |
| [G26](#g26-a-failed-library-load-also-says-the-library-is-empty) | Low | A failed library load also says "Your library is empty" | P5 |
| [G29](#g29-season-screen-shows-developer-notes-to-users) | Low | The season screen shows developer notes to users | P5 |
| [G30](#g30-add-all-seasons-fails-silently) | Low | "Add All Seasons" fails silently | P5 |
| [G31](#g31-a-title-owned-twice-shows-as-two-posters-and-counts-twice) | Low | A title owned in two formats shows as two posters and counts as two "titles" | P5 |
| [G32](#g32-a-whole-series-copy-cannot-give-up-one-season) | Low | A copy that owns the whole series can't give up one season | P5 |
| [G33](#g33-the-add-sheets-format-menu-shows-raw-values) | Low | The add sheet's format menu shows "BLURAY", "FOUR_K_ULTRA_HD" | P6 |
| [G35](#g35-a-change-during-the-first-discover-load-is-lost) | Low | A library change or search during Discover's first load is lost | P6 |
| [G42](#g42-revoking-other-sessions-forgets-this-devices-trust) | Low | "Revoke All Other Sessions" forgets this device's trust, which the server kept | P8 |
| [G43](#g43-deleting-the-account-ends-on-an-error) | Low | Deleting the account calls logout with a token the deletion revoked | P8 |
| [G45](#g45-the-setup-prompt-offers-email-and-can-go-missing) | Low | The "Protect Your Account" prompt offers email, which setup doesn't have, and misses accounts whose methods were switched off | P8 |
| [G46](#g46-devices-show-raw-timestamps) | Low | The Devices screen shows raw ISO timestamps | P8 |
| [G47](#g47-two-factor-setup-has-no-way-back) | Low | Two-factor setup can't go back from a mistyped number, and leaves the spent form after enrolling | P8 |
| [G48](#g48-with-the-camera-refused-the-scanner-is-a-black-screen) | Low | With camera access refused, the scanner is a black screen that says to point at a barcode | P12 |
| [G49](#g49-the-unknown-disc-form-records-blu-ray-unless-changed) | Low | The unknown-disc form records "Blu-Ray" unless changed, on the barcode's shared release record | P12 |
| [G51](#g51-no-platform-or-app-version-on-requests) | Low | Requests carry no platform or app version, so the server can't split its numbers by platform or release | P13 |
| [G52](#g52-impressions-send-at-most-20-titles-so-the-server-miscounts-longer-rows) | Low | Impressions send at most 20 titles, so the server's count for a longer row reads 20 | P13 |
| [G54](#g54-a-cancelled-plan-cant-be-resumed) | Low | A cancelled plan can't be resumed, only swapped for another tier | P9 |
| [G59](#g59-a-page-that-fails-to-load-stalls-the-list) | Low | A page that fails to load stalls the order and dispute lists; switching tabs mid-load can show the other tab's orders | P10 |
| [G64](#g64-invite-friends-calls-an-endpoint-the-backend-doesnt-have) | Low | Invite Friends calls an endpoint the backend doesn't have | P11 |
| [G65](#g65-one-incomplete-review-breaks-the-seller-dashboard) | Low | One incomplete review breaks the Seller Dashboard; dates show raw; an unrated seller reads "0.0" | P11 |
| [G12](#g12-error-handling-depends-on-server-message-wording) | Backend | Error handling depends on server message wording | P1 |
| [G36](#g36-opening-a-title-from-discover-counts-as-two-or-three-views) | Backend | Opening a title from Discover counts as two or three detail views (three or four from a scan) | P6, P12 |
| [G60](#g60-orders-and-disputes-list-oldest-first-and-a-dispute-can-be-filed-twice-or-lost) | Backend | Orders and disputes list oldest first; a second dispute on an order is accepted; a failed dispute write answers 201 | P10 |
| [G66](#g66-nothing-sends-notifications) | Backend | Nothing sends notifications: the preferences are stored and never read | P11 |

---

## Details

### G1. 429-specific error branches are unreachable
- [ ] Fixed

**Where:** `Service/AuthService.swift:223` (OTP verify → `AuthError.otpLocked`), `Service/SecurityService.swift:89` (SMS resend → `MFAError.smsResendRateLimited`)

**Problem:** Both catch `APIError.http(429, _, _)`, but `API/APIClient.swift:229` turns every 429 into `APIError.rateLimited` before the services see it. Those branches never run. Users get the generic rate-limit message instead of the specific copy, and the recovery flow never enters its "locked" state.

**Fix:** Catch `APIError.rateLimited` in those two services.

**Android:** Maps rate-limited responses to the intended typed errors.

### G2. Network failure during token refresh logs the user out
- [ ] Fixed

**Where:** `API/AuthRetryAPIClient.swift:153`

**Problem:** `refreshTokenOnce()` calls `onAuthFailure()` on *any* refresh error, including `networkUnavailable` and timeouts. If the access token expires while the device is briefly offline, the next request clears the session and shows "Your session expired. Please sign in again."

**Fix:** Force logout only when the refresh endpoint returns an HTTP rejection (or `token_revoked`). On network errors, rethrow and keep the session.

**Android:** Only an HTTP rejection of the refresh clears the session (plan D14).

### G3. Session survives app reinstall
- [ ] Fixed

**Where:** `Stores/AuthStore.swift:72`, `Stores/TokenStore.swift`

**Problem:** Keychain items outlive app deletion, and `AuthStore` treats any stored access token as signed in. Nothing resets the keychain on first launch. Deleting and reinstalling the app resumes the previous user's session. That's surprising for "sign out by deleting the app", and on shared devices it's a privacy problem.

**Fix:** On first launch (detected by a `UserDefaults` flag, which *is* wiped on uninstall), clear the session keys. Decide whether device trust should also reset.

**Android:** Not affected. Encrypted prefs are removed on uninstall and excluded from backup.

### G4. Impression retry queue grows without bound
- [ ] Fixed

**Where:** `Service/ImpressionBatcher.swift:84`, `:34`

**Problem:** On any failure, `pendingRetry = rows` re-queues *everything*, despite the "retry once" comment. While offline the queue keeps growing. Once `buffer + pendingRetry ≥ 50`, every new impression triggers an immediate flush, so each impression costs one failing network request.

**Fix:** Retry a batch at most once (then drop it), cap the queue size, and back off instead of flushing on every record.

**Android:** A failed batch goes once more with the next and is then dropped; at most 200 rows wait (the server's batch limit); a full buffer sends once, not on every row after it (Phase 13).

### G5. A failed search reads "No results found"
- [ ] Fixed

**Where:** `Stores/SearchStore.swift:54`; `Views/SearchView.swift:72–96`

**Problem:** When a search fails, `SearchStore` sets `errorMessage = "Failed to load search: \(error)"` (the raw Swift error), but `SearchView` never reads `errorMessage`: it shows "No results found / Try a different title", exactly as for a search that matched nothing. Offline or a server error looks like the title isn't in the catalog, and nothing offers a retry. (Phase 1 flagged the raw text from the store; Phase 6 found the screen never shows it.)

**Fix:** When `errorMessage` is set, show it (built from `error.userFacingMessage`) with a retry instead of the empty state.

**Android:** A failed search shows the user-facing message and "Try Again".

### G6. Cancelled requests reported as "No internet connection"
- [ ] Fixed

**Where:** `API/APIClient.swift:125`

**Problem:** The `default:` branch maps every `URLError`, including `.cancelled`, to `.networkUnavailable`. Only `SearchStore` and `RecommendationsStore` check `Task.isCancelled`. Other stores can show an offline error when a view's `.task` is cancelled, for example when navigating away mid-load.

**Fix:** Map `URLError.cancelled` to `CancellationError`.

### G7. Multipart uploads skip telemetry headers
- [ ] Fixed

**Where:** `API/APIClient.swift:280` (`uploadMultipart`)

**Problem:** Every other request sends `X-Flyk-Session` / `X-Flyk-Client-Ts`; avatar uploads don't.

**Fix:** Add the same telemetry block used in `request` and `requestFireAndCheck`.

### G8. Placeholder keychain service name
- [ ] Fixed

**Where:** `Stores/TokenStore.swift:9`, `Service/DeviceIDProvider.swift:16`

**Problem:** Both use `"com.yourcompany.flickpicks"`. Renaming it later orphans existing items: every user gets signed out, loses device trust (MFA prompts return), and gets a new device ID.

**Fix:** Pick the final name before launch. After launch, any rename needs a read-old/write-new migration.

### G9. `TokenStore.save` is not atomic
- [ ] Fixed

**Where:** `Stores/TokenStore.swift:23–25`

**Problem:** Three separate keychain writes. If the second or third fails, the stored access token, refresh token and user ID can come from different sessions.

**Fix:** Store them as a single encoded item, or write all three and roll back on failure.

### G10. Decode logging runs in release builds
- [ ] Fixed

**Where:** `Models/MediaItem.swift:19`, `:26`

**Problem:** `MediaItem` tries the movie shape first and `print`s the failure without an `#if DEBUG` guard. Every TV item in every search logs a "❌ Movie decode error" in production.

**Fix:** Guard with `#if DEBUG`, or choose the shape from `media_type` first.

### G11. Silent fallbacks misrepresent unknown values
- [ ] Fixed

**Where:** `Models/Profile/MembershipDTO.swift:29`, `Models/LibraryItem.swift:34`

**Problem:** An unknown membership tier falls back to `.free`, even though `MembershipTier` has a `.default_` case ("—"). An unknown item condition falls back to `.new`. If the server adds a value, users see "Free" or "New" instead of a neutral placeholder.

**Fix:** Fall back to `.default_` for tiers. Consider a neutral/unknown case for condition.

**Android:** Tiers still match iOS. Conditions no longer do: since CLI-58 (2026-12-24, backend DEC-44) Android has `UNKNOWN` ("Not sure"), reads a condition it has no case for as that, and starts the add sheet on it. iOS does the same once CLI-28 is built.

### G12. Error handling depends on server message wording
- [ ] Fixed (needs backend)

**Where:** `Service/SecurityService.swift:109` (the substring `"last"` separates last-method from wrong-password on MFA disable), `Models/Profile/OrderDTO.swift:122` (`OrderError.map409` matches substrings of the 409 message)

**Problem:** Any copy change on the server silently changes client behavior.

**Fix:** Ask the backend for stable `code` values in the error envelope for these cases, then switch on `serverCode`.

**Android:** Ported with the same substring logic for parity.

### G13. Barcode lookup and submission are stubbed
- [ ] Fixed

**Where:** `Service/BarcodeService.swift:57` (lookup always returns `nil`), `:67` (submission always throws `noTMDBMatch`); the real calls are commented out at `:41–55`

**Problem:** Both endpoints have shipped on the backend (DEP-12), but iOS still has the stubs, so every scan ends on the "Tell Us About This Title" form and every submission says "No TMDB match found". Removing the stubs is no longer enough: on 2026-10-14 (DEP-16) the lookup's answer became an envelope, `{item, status, votes, votesAgainst, alternatives, yourVote}`, and the commented-out code decodes the bare title the endpoint used to return, so it would fail on every mapped barcode and fall through to the form all the same.

**Fix:** Call both endpoints, and read the lookup's title from `item`. The backend spec also asks clients to offer a disputed barcode's `alternatives` and a "this is wrong" flag (EP-029c/d); neither app does yet.

**Android:** Calls both endpoints and reads `item`; a 404 is "unknown title" (Phase 12). No voting or flagging yet, like iOS.

### G14. `changeLostPassword` requires a response body
- [ ] Fixed

**Where:** `Service/AuthService.swift:234`

**Problem:** The response is decoded as `{ message }` but never used. If the server ever returns an empty 2xx, the user sees an error even though the password *was* changed.

**Fix:** Decode as an empty-tolerant response (`requestVoid`). Same consideration for `requestMFAReset`.

**Android:** Ignores the response body for both calls.

### G15. Search fails entirely on one malformed result
- [ ] Fixed

**Where:** `Service/SearchService.swift:12`

**Problem:** Search decodes `[MediaItem]` strictly, while the recommendation rows use `LenientArray`. If one result matches neither the movie nor the TV shape, the whole search fails, and because of G5 the screen then says "No results found".

**Fix:** Decode `LenientArray<MediaItem>`.

**Android:** Search results are lenient.

### G16. Library fetch reads only the first page
- [ ] Fixed

**Where:** `Service/LibraryService.swift:20`

**Problem:** `GET /v1/users/inventory/media` returns the paginated envelope `{items, page, totalPages, totalItems}`, but iOS sends no `page`/`limit` and never requests later pages. The backend defaults to page 1 of 20 titles and caps `limit` at 100 (`UserInventoryController.getUserInventory`), so a library of more than 20 titles is silently truncated: the rest don't show in the Library and the header counts are low. The list comes back whole only after an add, edit or removal, whose responses are unpaged.

**Fix:** Request `limit=100` and page until `page >= totalPages`.

**Android:** Reads every page at `limit=100` (`LibraryService.fetchLibrary`, Phase 5).

---

### G17. Poster requests send the bearer token to any host
- [ ] Fixed

**Where:** `Components/AsyncPosterImage.swift:86`

**Problem:** The poster loader attaches `Authorization: Bearer <access token>` to every poster request, whatever host `posterUrl` names. The API spec shows `posterUrl` values on `cdn.flykpicks.com`, so the access token goes to the CDN (and into its logs), and would go to any third-party image host the backend ever returns.

**Fix:** Attach the token only when the URL's scheme, host and port match `AppConfig.baseURL`.

**Android:** The image client attaches the token only to the API origin (`AuthInterceptor(onlyOrigin = …)`, tested in `ImageClientTest`).

---

### G18. "See All" looks tappable but does nothing
- [ ] Fixed

**Where:** `Components/SearchGenreRow.swift:33`, `Components/LibraryGenreRow.swift:33`, and the Discover rows (`Views/SearchView.swift:251`)

**Problem:** Every genre row header ends in a brass "See All", styled like the app's other links, but it is a plain `Text` with no action.

**Fix:** Either open a full list for the genre, or remove the label.

**Android:** Matches iOS (a plain label) until the product decides.

---

### G19. TopBand covers the wordmark on iPhones with a short status bar
- [ ] Fixed

**Where:** `Components/TopBand.swift:13,34`; `topBandHeight` in `DecoAuthScreen.swift:6` and seven screens under `Views/`

**Problem:** `TopBand` is 84pt tall (plus 4pt of rules) measured from the top of the screen, but screens start their content `topBandHeight` = 52pt below the *safe area*. On iPhones with a 59pt safe area that leaves a 23pt gap; on an iPhone SE (20pt status bar, supported on iOS 18) content starts at 72pt while the band ends at 88pt, so the band, which is drawn on top, hides the top 16pt of the wordmark.

**Fix:** Size the band from the safe area (status bar + a fixed height), and derive `topBandHeight` from the same constant.

**Android:** The band is the status bar inset + 28dp, and content starts 52dp below the status bar (`TopBandDefaults`), so the gap is the same 20dp on every device.

---

### G20. Signing in lands on the tab the last session left off
- [ ] Fixed

**Where:** `RootView.swift:16` (`@State private var selectedTab = 0`)

**Problem:** `selectedTab` belongs to `RootView`, which stays alive across sign-out; only its `if auth.isAuthenticated` branch is swapped. Signing out happens on the Profile tab, so the next sign-in, possibly by a different user, opens on Profile instead of Library.

**Fix:** Reset `selectedTab` to 0 when `isAuthenticated` becomes true (or key the `TabView` on the session).

**Android:** Each sign-in builds a fresh shell that starts on Library.

---

### G21. The previous account's data survives sign-out
- [ ] Fixed

**Where:** `Stores/AuthStore.swift` (`logout()` resets only auth state); `Stores/ProfileStore.swift:14,19` (one `cached_user_profile` key, loaded at init); `Stores/RecommendationsStore.swift:91–92` (`loadIfNeeded` runs once per app run)

**Problem:** Signing out clears tokens and auth state but no other store. On a shared device the next account sees the previous account's cached profile until a fetch replaces it, and recommendations built from the previous account's library and search history until something marks them stale. The library shows the old list until its reload finishes.

**Fix:** Reset every per-user store on sign-out (and on session expiry), and key the profile cache by user id.

**Android:** Every store holding the account's data is a `PerUserState`. `AuthViewModel` resets them all on sign-out, on session expiry and again on sign-in, and a result still in flight for the previous account is dropped (Phase 5; only the library exists so far).

---

### G22. The Library search field filters nothing
- [ ] Fixed

**Where:** `Views/LibraryView.swift:24–40,53`

**Problem:** The "Search your collection" field writes to `query`, and a `filtered` property applies it, but nothing reads `filtered`: the rows are built by `itemsByGenre` from `libraryStore.items`. Typing in the field changes nothing on screen.

**Fix:** Group `filtered` instead of `libraryStore.items`, and show a "no results" state when the filter leaves nothing.

**Android:** The rows are filtered by title as you type; the header counts stay for the whole library; no match shows "No results found".

---

### G23. A slow genre fetch files the whole library under "—"
- [ ] Fixed

**Where:** `Models/LibraryItem.swift:31`; `RootView.swift:72–74`; `Views/LibraryView.swift:113–116`; `Models/Genre.swift:38–40`

**Problem:** A title's genre names are looked up once, when the library response is decoded. The genre table is fetched by a separate task that starts at the same time, so if the library answers first (or the genre fetch fails, which is silent and not retried), every title gets "—" and the Library is one long row titled "—" until some later reload.

**Fix:** Wait for the genre table before mapping titles, or keep the genre ids on the item and resolve names when rendering. Retry a failed genre fetch.

**Android:** Every library load waits for `GenreStore.loadIfNeeded()` first, and a failed genre fetch is retried by the next load.

---

### G24. An empty season list is read as owning no seasons
- [ ] Fixed

**Where:** `Models/LibraryItem.swift:39`; `Stores/LibraryStore.swift:69–73`; `Views/TVSeasonDetailView.swift:23–34`

**Problem:** The backend documents a unit's `ownedSeasons` as "null/empty means whole series" (`InventoryUnitDTO`). iOS treats only `nil` that way. A unit that arrives with `[]` owns no season as far as the season rows are concerned, and the season screen offers "Add Season N" for it, which would replace whole-series ownership with that one season.

**Fix:** Map an empty list to `nil` when building `LibraryItemImpl`.

**Android:** An empty list becomes null (whole series) in `toLibraryItems`.

---

### G25. Poster fallback URL uses a parameter the server rejects
- [x] Fixed: moot since 2026-12-21. Both apps deleted the fallback (backend CLI-24); a title with no `posterUrl` shows the placeholder.

**Where:** `Components/AsyncPosterImage.swift:16–17`

**Problem:** When a title has no `posterUrl`, iOS builds `v1/media/poster?mediaID=<id>`. The endpoint's parameter is `flyksId` (`MediaController.getMediaPoster`, and the `posterUrl`s the server itself emits are `/v1/media/poster?flyksId=…`), so the request is a 400 and the title keeps its placeholder. (`v1/media/detailImage` does take `mediaID`.)

**Fix:** Send `flyksId`.

**Android:** The fallback sends `flyksId` (`posterRequestUrl`). Phase 2 had copied `mediaID` from iOS.

---

### G26. A failed library load also says the library is empty
- [ ] Fixed

**Where:** `Views/LibraryView.swift:73–95`

**Problem:** The error view shows when there is an error and no items; the empty state shows when there are no items and nothing is loading. After a failed first load both conditions hold, so the screen reads "Couldn't load your library…" with "Your library is empty" beneath it. The empty state also flashes for a frame before the first load starts.

**Fix:** Track whether a load has succeeded and show the empty state only then.

**Android:** One state at a time: spinner until a load succeeds or fails, then the error, the empty state, or the rows.

---

### G27. Removing a series' last copy leaves an endless spinner
- [ ] Fixed

**Where:** `Views/TVSeasonDetailView.swift:360–370`; `Views/LibraryItemDetailView.swift:32,66–68`

**Problem:** Taking the last season off a series' only copy removes the copy and dismisses the season screen. That returns to the title's screen, which now has no copies to show and renders its `ProgressView` forever. The same happens if the title is removed elsewhere while its screen is open.

**Fix:** Dismiss the title screen too when its title has no copies left.

**Android:** Both screens close themselves once the library has loaded and holds no copy of the title (after any removal still in flight has been confirmed).

---

### G28. Library detail screens are unreadable in dark mode
- [ ] Fixed (not run on a device; from the code)

**Where:** `Views/LibraryItemDetailView.swift:104,172,219`; `Views/TVSeasonDetailView.swift:96,114,171`; `Components/EditLibraryItemSheet.swift:47,163,240`

**Problem:** These screens use UIKit's grouped-list colors (`systemGroupedBackground` and its secondary and tertiary variants), which turn black and dark gray in dark mode, under text in the fixed near-black `DecoTheme.ink`. Nothing in the project pins the app to light mode (no `preferredColorScheme`, no `UIUserInterfaceStyle`). The rest of the app paints its own cream backgrounds and is unaffected.

**Fix:** Pin the app to light mode, or use the Deco palette on these screens.

**Android:** Light-only (plan D13), with the light values of those colors as fixed tokens (plan D27).

---

### G29. Season screen shows developer notes to users
- [ ] Fixed

**Where:** `Views/TVSeasonDetailView.swift:123–138`

**Problem:** The Episodes and Cast cards read "Backend support for per-season episode data is pending. See gap analysis." (and the same for cast). That is a note to the team, shown to every user who opens a season.

**Fix:** Drop the subtitles, or hide the cards until the data exists.

**Android:** The cards say only "Episode list coming soon" and "Cast information coming soon".

---

### G30. "Add All Seasons" fails silently
- [ ] Fixed

**Where:** `Views/LibraryItemDetailView.swift:235–241`

**Problem:** The button's request runs under `try?`. When it fails, nothing happens: no message, and the button stays as it was.

**Fix:** Report the failure, as the season screen does for its own changes.

**Android:** A failure shows the "Couldn't update seasons" alert; the buttons are disabled while a change is in flight.

---

### G31. A title owned twice shows as two posters and counts twice
- [ ] Fixed (needs a product decision)

**Where:** `Components/LibraryGenreRow.swift:27,45`; `Views/LibraryView.swift:59`

**Problem:** The Library lists one entry per physical copy. A film owned on DVD and Blu-Ray appears as two identical posters side by side, both opening the same title screen, and adds two to the "TITLES" count and to its row's "N titles".

**Fix:** Decide whether the Library lists titles or copies. If titles, group by `titleId` (and long-press "Remove" then needs to say which copy).

**Android:** Matches iOS (one poster per copy) until the product decides.

---

### G32. A whole-series copy cannot give up one season
- [ ] Fixed

**Where:** `Views/TVSeasonDetailView.swift:246,317–338`

**Problem:** `performRemoveSeason` has a branch for a copy that owns the whole series (turn it into an explicit list minus this season), but the "Remove" button is only drawn for copies that already have a season list. The branch can't run, `allSeasonNumbers` is passed in only for it, and a whole-series copy has no way to drop a season short of removing the copy.

**Fix:** Show "Remove" for whole-series copies too, or delete the branch and the parameter.

**Android:** Matches the iOS screen: no "Remove" on a whole-series copy.

---

### G33. The add sheet's format menu shows raw values
- [ ] Fixed

**Where:** `Components/AddToLibrarySheet.swift:100`

**Problem:** The Format menu's label is `selectedFormat.rawValue`, so it reads "BLURAY" or "FOUR_K_ULTRA_HD", while the menu's own items, the Condition menu, the per-season menus and the edit sheet all use display names ("Blu-Ray", "4K UHD").

**Fix:** Use `selectedFormat.displayName`.

**Android:** Display names throughout.

---

### G34. Retrying a partly failed add duplicates seasons
- [ ] Fixed

**Where:** `Components/AddToLibrarySheet.swift:393–411`

**Problem:** Seasons picked in different formats or conditions are saved as one request per format and condition. If a later request fails, the sheet shows the error but keeps every season selected, though the earlier requests already added theirs. Tapping Save again sends them all again, and the library ends up with a second copy of the seasons that were saved the first time.

**Fix:** Drop the seasons already saved from the selection (and say they were added), or save everything in one request.

**Android:** The saved seasons leave the selection and the error starts "Added Season 1."; Save sends only the rest.

---

### G35. A change during the first Discover load is lost
- [ ] Fixed

**Where:** `Stores/RecommendationsStore.swift:121–122`, `:143–184`

**Problem:** `markStale` returns early until the first full load has finished. A library change or a search that lands while that load is in flight is dropped, and the load's "Because You Own It" or "Based on Searches" rows may have been fetched before it, so they stay out of date until the next change. Rows also have no notion of which fetch is newest: a pull to refresh racing a row's reload keeps whichever answer arrives last.

**Fix:** Let `markStale` reload the affected rows while the first load is in flight, and keep only the latest fetch's answer per row.

**Android:** Both (`RecommendationsStore`, Phase 6).

---

### G36. Opening a title from Discover counts as two or three views
- [ ] Fixed (needs backend)

**Where:** `Views/SearchItemDetailView.swift:31–37`; backend `TelemetryRoutes` (`/v1/media/detailImage`, `/v1/media/{flyksId}`, `/v1/media/tv/{flyksId}/seasons` are all detail views)

**Problem:** The detail screen calls `GET /v1/media/{flyksId}`, the endpoint the backend added so a tap could be attributed, and its backdrop loads `/v1/media/detailImage`; a series also loads its seasons. The backend counts each of these as a view of the title. Its own comment says the `detailImage` entry is an interim proxy to be removed once iOS adopts `GET /v1/media/{flyksId}`, which iOS now has, so every Discover tap is counted twice (three times for a series). The Library's title screen counts twice for a series (backdrop and seasons).

A scanned disc adds one more: the barcode lookup (or the unknown-disc submission) is itself counted as a view of the title it resolves to, before "View Details" opens the same detail screen with `search.barcode`.

**Fix:** Remove `/v1/media/detailImage` from the backend's detail routes, and decide whether the seasons request should count, and whether a scan the user then opens is one view or two.

**Android:** Makes the same requests as iOS, so the counts match iOS until the backend changes.

---

### G37. Most photos can't become an avatar
- [ ] Fixed

**Where:** `Views/Profile/ProfileHeaderView.swift:121–122`, `Service/ProfileService.swift:39–44`; backend `AvatarImageProcessor.Format.of`, `AvatarService.MAX_UPLOAD_BYTES`

**Problem:** The picked photo's original bytes are uploaded, labeled `image/jpeg` and `avatar.jpg` whatever they are. The server reads only JPEG and PNG (by their signatures) and only up to 5 MB. iPhone camera photos are HEIC by default, so most photos are refused with 400 `avatar_unsupported_type`, and large ones with 413. Nothing tells the user (G38). The original also carries its EXIF data, location included, to the server, which then strips it.

**Fix:** Decode the photo and upload a JPEG scaled to about 1024 px a side (the server stores 512 px at most).

**Android:** Decodes any format the platform reads, scales to at most 1024 px a side, flattens transparency onto white and uploads a JPEG (`ImageDecoderAvatarEncoder`, Phase 7). A failure says why.

---

### G38. Profile errors are never shown
- [ ] Fixed

**Where:** `Stores/ProfileStore.swift:8–10` (`errorMessage`, `displayNameTakenError`, `membershipError`), `Views/Profile/ProfileHeaderView.swift:188–196`

**Problem:** `ProfileStore` records why a load, an edit or an avatar change failed, but no view reads any of it. Edit Profile's Save closes the sheet whether or not the server accepted the change, so a taken or invalid display name looks saved until the old name reappears. A refused or failed avatar upload or removal shows nothing at all.

**Fix:** Keep the sheet open on failure and show the reason (under the display name for `display_name_taken` / `display_name_invalid`); alert on avatar failures.

**Android:** Both (Phase 7).

---

### G39. "Report a Bug" sends nothing
- [ ] Fixed

**Where:** `Views/Profile/HelpSupportView.swift:47–64`

**Problem:** The bug report sheet's Submit clears the description and shows "Bug Report Submitted / Thanks for helping us improve FlykPicks!", but the description is never sent anywhere. The backend has no endpoint for bug reports.

**Fix:** Send it somewhere: an email to support, or a backend endpoint.

**Android:** "Report a Bug" opens an email to support with the app version and device filled in (Phase 7).

---

### G40. A wrong code or password is sent twice
- [ ] Fixed

**Where:** `API/AuthRetryAPIClient.swift:30–38` (and the same block at `:53`, `:77`, `:101`)

**Problem:** Any 401 other than `token_revoked` refreshes the token and resends the request. The backend also answers 401 for a wrong enrollment code (`invalid_code`) and a wrong password when turning a method off (`invalid_password`), so those are refreshed and sent again with the same wrong value. The second attempt counts too: an SMS enrollment locks after 5 wrong codes (`mfa.code.maxAttempts`), which is reached after three typed ones, and each typo also rotates the refresh token.

**Fix:** Refresh only for the auth filter's codes (`missing_bearer_token`, `empty_bearer_token`, `invalid_token`, `auth_error`) or a 401 with no code.

**Android:** Does that (`TokenAuthenticator`, Phase 8).

---

### G41. MFA errors show raw codes and take the wrong branch
- [ ] Fixed

**Where:** `Service/SecurityService.swift:84–135`; backend `MfaErrorCode` (MFA-10)

**Problem:** The backend moved every MFA rejection to one table of codes and statuses, and its message is the bare code. iOS still branches on the statuses from before: turning a method off expects 400 for a wrong password or the last method and 404 for one not enrolled, but gets 401 `invalid_password` (also resent, G40), 409 `last_method_cannot_disable` and 409 `method_not_enabled`, so each shows its raw code. Authenticator regeneration's cooldown is now a 429 with `nextAllowedAt`, not the 409 iOS waits 60 s on; the resend 404 is now 400 `invalid_verification` or 410; `TOTPNotEnrolled` and `backupCodesNoMFAEnabled` can't happen. A wrong code, an expired one and a bad phone number all read as "invalid_code", "verification_expired", "invalid_phone_number".

**Fix:** Map by `serverCode`, with wording for each code a screen can hit.

**Android:** Does that (`SecurityService.mfaError`, Phase 8); a code that expired or was guessed too often sends the setup back a step.

---

### G42. Revoking other sessions forgets this device's trust
- [ ] Fixed

**Where:** `Views/Profile/ActiveSessionsView.swift:290`; backend `SessionService.revokeAllSessions`

**Problem:** After "Revoke All Other Sessions" iOS deletes its own device-trust token. The server keeps this device's session and trust (`exceptCurrent` spares both), so the next sign-in here asks for a code it needn't.

**Fix:** Keep the trust token; clear it only when this device's trust is withdrawn (stop trusting it or all devices, a password change, turning a method off).

**Android:** Keeps it (`DevicesViewModel`, Phase 8).

---

### G43. Deleting the account ends on an error
- [ ] Fixed

**Where:** `Views/Profile/SecurityView.swift:381–383`; backend `UserService.deleteUser`

**Problem:** Deleting the account revokes every session, the caller's included. iOS then calls `logout()`, which sends the revoked token; the server answers `token_revoked` and Login opens showing that failure instead of saying the account was deleted.

**Fix:** After a successful deletion, clear the session locally without calling logout.

**Android:** Clears the session and this device's trust and returns to Login with "Your account has been deleted." (Phase 8).

---

### G44. Regenerating the authenticator never takes effect
- [ ] Fixed

**Where:** `Views/Profile/SecurityView.swift:394–414`, `:521–571` (`RegeneratedTOTPSheet`); backend `TotpService.regenerate` / `verify`

**Problem:** `POST /v1/users/me/mfa/totp/regenerate` only stores a pending secret ("the active secret stays live until the new pending secret is verified", for 10 minutes). iOS shows the new QR code with "Your previous code will stop working" and a Done button, but never sends a code from it to `/totp/verify`, so the new secret is never activated. A user who replaces the entry in their authenticator app is left with codes the server rejects; if they delete the old entry they can't sign in with the authenticator at all. Confirming would also have issued a new set of backup codes.

**Fix:** After scanning, ask for a code from the new secret, send it to `/totp/verify`, and show the backup codes it returns. Tell the user the current code works until then.

**Android:** Does that (Phase 8).

---

### G45. The setup prompt offers email, and can go missing
- [ ] Fixed

**Where:** `Views/Profile/SecurityView.swift:127–145`

**Problem:** "Protect Your Account" says "Set up email verification or an authenticator app", but the setup screen offers SMS and an authenticator app only (the backend has email enrollment, `/v1/users/me/mfa/email/*`). It shows only when the method list is empty, and the server lists every method ever enrolled, so an account whose methods were all switched off (an operator reset) never sees it.

**Fix:** Match the wording to what setup offers (or add email to setup), and show the prompt whenever no method is on.

**Android:** Says "text-message codes or an authenticator app", and shows it whenever none is on (Phase 8). Email enrollment isn't offered, as on iOS.

---

### G46. Devices show raw timestamps
- [ ] Fixed

**Where:** `Views/Profile/ActiveSessionsView.swift:344–352`

**Problem:** "Last active" and "Last used" print the server's ISO-8601 string ("Last active: 2026-10-07T20:00:00Z").

**Fix:** Format them as local dates and times.

**Android:** Does ("Last active: Oct 7, 2026, 8:00 PM", in the device's time zone).

---

### G47. Two-factor setup has no way back
- [ ] Fixed

**Where:** `Views/Profile/MFASetupView.swift:88–144`, `:60–69`

**Problem:** Once a code is sent, the SMS card has no way back to the number, so a typo means leaving the screen. Resend waits a minute only after a resend, so the first one can go at once and spend one of the few the server allows per quarter hour. After the backup codes are dismissed, the screen stays showing the spent form; a second Verify fails.

**Fix:** Offer "Change" on the number, wait from the first send, and leave the screen once setup is done.

**Android:** Does all three (Phase 8).

---

### G48. With the camera refused, the scanner is a black screen
- [ ] Fixed

**Where:** `Components/BarcodeScannerView.swift:19` (`try? scanner.startScanning()`), `Views/BarcodeFlowView.swift:89` (checks `isSupported` only)

**Problem:** The sheet checks only that the device can scan, not that the app may use the camera. If camera access was refused, `startScanning()` throws, the error is discarded, and the user sees black with "Point at the barcode on the back of your disc" and no way forward.

**Fix:** Check `DataScannerViewController.isAvailable` too, and when access is refused, say so and link to Settings.

**Android:** Asks when the scanner opens; if refused it explains why the camera is needed and offers to ask again, and once the system stops asking it points to Settings (Phase 12).

---

### G49. The unknown-disc form records Blu-Ray unless changed
- [ ] Fixed (product decision)

**Where:** `Views/BarcodeFlowView.swift:243` (format defaults to `.bluray`), `:325` (always sent); backend `BarcodeCatalogService.linkBarcodeToTitle`

**Problem:** The form always sends a format, Blu-Ray unless the user changes the menu. The backend stores a submission's format on the barcode's shared release record, and treats a release's format as authoritative over any later inventory add that supplies the same barcode (no client sends one yet). It deliberately leaves the format empty when a submission names none, for this reason; but since the app always names one, a DVD submitted without touching the menu is recorded as Blu-Ray for that barcode.

**Fix:** Start the menu on "Not sure" and leave `format` out unless one is picked.

**Android:** Same as iOS (Blu-Ray by default, always sent), pending a decision.

---

### G50. Row-views are timed from the wrong moments
- [ ] Fixed

**Where:** `Views/SearchView.swift:224–231` (`onAppear` / `onDisappear` on the row), `:141` (background only flushes)

**Problem:** A row's view runs from `onAppear` to `onDisappear`, and neither fires when the app goes to the background. A row on screen when the user leaves the app stays "in view": when it's next scrolled away, its `dwellMs` includes the whole absence, overnight if need be, and if the app is killed in the background the view is never sent at all, though the backend's brief calls the background flush "load-bearing" for exactly these rows. A row's clock also starts while it still shows placeholders, so slow loads count as viewing time.

**Fix:** End the open row-views when the scene leaves the foreground, before flushing, and start new ones on return; start a row's clock when its titles show.

**Android:** Views end when the app stops (and when the scanner's sheet covers the rows), are flushed then, and start again on return; a row counts from when it's on screen with its titles (Phase 13).

---

### G51. No platform or app version on requests
- [ ] Fixed

**Where:** `API/APIClient.swift:109–110`, `:374–375` (only the session and client-time headers)

**Problem:** The backend records `X-Flyk-Platform` and `X-Flyk-App-Version` on every telemetry event and tags their absence (`platform_missing`, `appVersion_missing`). iOS sends neither, so its events can't be told from another client's by platform, and a regression can't be traced to a release.

**Fix:** Send `X-Flyk-Platform: ios` and the bundle's short version on every request but posters.

**Android:** Sends `android` and its version name (Phase 13).

---

### G52. Impressions send at most 20 titles, so the server miscounts longer rows
- [ ] Fixed

**Where:** `Service/ImpressionBatcher.swift:71` (`itemIds.prefix(20)`)

**Problem:** The server keeps the first 20 ids of a row-view itself, and records the length of the list it was sent as the row's `itemCount`. Cutting the list on the device makes every row of more than 20 titles count as 20.

**Fix:** Send every id; the server trims.

**Android:** Sends every id (Phase 13).

---

### G53. The Payment Wallet never loads
- [ ] Fixed

**Where:** `Views/Profile/PaymentWalletView.swift:157–158`; `Service/PaymentService.swift:74`, `:83`

**Problem:** The wallet fetches the saved cards and the payout status together, and fails as a whole if either fails. The backend has no payout endpoints at all (no Stripe Connect; `GET /v1/users/me/payout/status` answers 404), so every visit ends on the error and Retry, and the saved cards can't be seen, added or removed. The Payouts section had no onboarding button anyway, though the service has the call. The iOS repo's own reconciliation doc (FEAT-P02) already says to hide the section.

**Fix:** Drop the payout call and section until the backend defines payouts, or at least load the cards without it.

**Android:** No Payouts section, and no payout calls (Phase 9).

---

### G54. A cancelled plan can't be resumed
- [ ] Fixed

**Where:** `Views/Profile/MembershipView.swift:171` (the current tier always shows "Current Plan")

**Problem:** After cancelling, the current tier's card still reads "Current Plan", with no button. The only way to keep paid features is to switch to a different tier. The server accepts the same tier again and clears the cancellation.

**Fix:** When the plan is cancelled, offer "Resume" on its card.

**Android:** "Resume Plan" on the cancelled tier's card (Phase 9).

---

### G55. Orders & Rentals never loads
- [ ] Fixed

**Where:** `Views/Profile/OrderHistoryView.swift:138` (`fetchOrders(type: selectedType, …)`); `Models/Enums/OrderType.swift`, `Models/Enums/OrderStatus.swift`; `Models/Profile/OrderDTO.swift:7`, `:9`, `:31–34`, `:44`, `:52–53`, `:66`

**Problem:** Checked against the backend source (`OrderController`, `OrderService`, `OrderRepository`):
- The screen always filters by type, and sends `SALE` / `RENTAL`. The server takes `purchase` / `rental` and answers anything else with 400 `Invalid type: SALE`, so both tabs open on the error and Retry.
- Past that, iOS can't read the orders the server makes. Creating an order records no title ("no catalog/title lookup available"), and no format or condition when the copy can't be found, but iOS's `itemTitle`, `mediaFormat` and `condition` are required, so one such order fails its whole page. A timeline step's `date` is null until it happens; iOS requires that too.
- The values don't match. Statuses come back lowercase, with two renamed (`pending`, `confirmed`, `shipped`, …), types as `sale` / `rental`, formats lowercased (`bluray`). Every status reads "—", every format "DVD" (iOS's fallback), and `isRental` (`type == "RENTAL"`) is never true.
- A rental's dates and late fee are top-level fields on the order. iOS reads a nested `rentalInfo` the server doesn't send, so Rental Details never shows.

**Fix:** Send `purchase` / `rental`; make the title, format, condition and step date optional; take the server's values (or match case-insensitively); read the rental fields from the top level.

**Backend DEC-17 (2026-10-31):** the server now uses the enum names in and out, as iOS does: `SALE` / `RENTAL` when listing, filtering and creating, the `OrderStatus` names (all filterable), and format names. The first and third problems are gone. iOS still has to send `SALE` / `RENTAL` when creating an order (`OrderCreationType` sends `purchase` / `rental`, now a 400), make the fields optional and read the rental fields from the top level.

**Android:** Does all four (Phase 10). An order without a title reads "Untitled item", and one without a known format shows no format.

---

### G56. A dispute can never be filed
- [ ] Fixed

**Where:** `Models/Enums/DisputeReason.swift`, `Models/Enums/DisputeStatus.swift`, `Models/Enums/ResolutionType.swift`; `Views/Profile/FileDisputeView.swift:313` (`status: .delivered`); `Models/Profile/DisputeDTO.swift:7`, `:30`, `:37`

**Problem:** The backend's dispute values are camelCase, both ways (`DisputeService`): reasons `notAsDescribed`, `damaged`, `neverReceived`, `wrongItem`, `other`; statuses `open`, `underReview`, …; resolutions `fullRefund`, `partialRefund`, `replacement`, `returnAndRefund`. iOS uses SCREAMING_SNAKE throughout, so:
- File a Dispute fetches its orders with `status=DELIVERED`, which the orders endpoint refuses (it takes `delivered`). The screen opens on the error and never reaches the form.
- If it did, filing would send `NOT_AS_DESCRIBED` / `FULL_REFUND` and get 400 `Invalid reason`.
- Each status filter on the list (anything but All) is refused the same way.
- What comes back falls through to iOS's fallbacks: every reason reads "Other", every status "Open".

A description is optional on the server, so a dispute filed elsewhere may have none, and an older one may lack its order snapshot. iOS requires both and can't show such a dispute.

**Fix:** Use the server's values, and make the description and order summary optional.

**Backend DEC-17 (2026-10-31):** the server now uses the enum names in and out (`NOT_AS_DESCRIBED`, `UNDER_REVIEW`, `FULL_REFUND`, …), which is what iOS sends and expects, and the orders filter takes `DELIVERED`. Only the optional description and order summary are left.

**Android:** Uses the server's values; the description and order summary are optional (Phase 10).

---

### G57. "File Dispute" on an order does nothing
- [ ] Fixed

**Where:** `Views/Profile/OrderDetailView.swift:226–227` (an empty `Button` action)

**Problem:** Every order's detail ends in a red "File Dispute" button whose action is empty. It shows on any order, though iOS's own File a Dispute screen says only delivered orders can be disputed.

**Fix:** Open File a Dispute for that order, and show the button on delivered orders only.

**Android:** "File Dispute" shows on delivered orders and opens File a Dispute for that order; once filed, the new dispute opens (Phase 10).

---

### G58. Extend Rental and the dispute actions call routes the backend doesn't have
- [ ] Fixed

**Where:** `Views/Profile/OrderDetailView.swift:267–272`; `Views/Profile/DisputeDetailView.swift:284`, `:297`, `:312`; `Service/OrderService.swift` (`extendRental`), `Service/DisputeService.swift` (`sendMessage`, `acceptResolution`, `escalate`)

**Problem:** The backend has no rental routes and no dispute message, accept or escalate routes. Its spec says disputes "can be filed and viewed but never acted upon", and every dispute stays open. So Extend Rental, Send Message, Escalate to Support and Accept Resolution always fail. A failed extension also replaces the whole order with its error, since the detail shows `errorMessage` ahead of the order.

**Fix:** Hide these until the backend has the routes.

**Android:** Leaves all four out; the calls stay in the services, unused (Phase 10).

---

### G59. A page that fails to load stalls the list
- [ ] Fixed

**Where:** `Views/Profile/DisputeListView.swift:93–99`; `Views/Profile/OrderHistoryView.swift:71`, `:134–138`

**Problem:** On Disputes, the next page is fetched by a spinner's `.task`. If that request fails, `hasMore` stays true and the task doesn't run again, so the spinner turns forever. On Orders & Rentals a failed page is dropped silently, and the next try waits for the last row to scroll out of view and back. Switching between Purchases and Rentals doesn't cancel the load in flight, so a slow answer for one tab can land under the other.

**Fix:** Say the page failed and offer to try again; cancel the previous tab's load on a switch.

**Android:** The end of each list says why a page failed and offers Try Again; a switch drops the old tab's answer (Phase 10, `PagedList`).

---

### G60. Orders and disputes list oldest first, and a dispute can be filed twice or lost
- [ ] Fixed

**Where:** backend `OrderRepository.findByBuyerId`, `DisputeRepository.findByBuyerId`, `DisputeRepository.save`, `DisputeService.fileDispute`

**Problem:** Found reading the backend for Phase 10; not iOS issues.
- Both lists page through `find(filter)` with no sort, so they come back in storage order, usually oldest first. A long history opens on its oldest orders, and a new dispute lands on the last page.
- The spec (EP-073) says a second dispute on an order is refused with 409. Nothing checks, so the same order can be disputed again and again.
- `DisputeRepository.save` logs a failed insert and carries on, so filing answers 201 with a dispute that was never stored.

**Fix:** Sort both lists newest first; refuse a second dispute on an order; let a failed insert fail the request.

**Android:** Can't fix any of these on the client. It files from the application scope, so leaving the screen mid-request can't lead to a second filing, and it reads a 409 as "This order already has a dispute." for when the server sends one (Phase 10).

---

### G61. Turning push notifications off turns them back on
- [x] Fixed: the backend's EP-070 takes `pushEnabled` (DEC-11), and both apps' master switch sends it alone (iOS CLI-17 aacaff4; Android CLI-50, 2026-12-26).

**Where:** `Views/Profile/NotificationsSettingsView.swift:61`, `:159`, `:182`

**Problem:** The backend can't change `pushEnabled`: its PATCH takes one category's `push` and `email` and nothing else, so every answer says `pushEnabled: true`. Turning the master switch off sends `push: false` for each category, then sets the switch from each answer, back to on. The switch's `onChange` fires on that, and turns every category's push back on.

**Fix:** Show the switch as on while any category has push on, and don't set it from the answer; or have the backend accept `pushEnabled`.

**Android:** Until CLI-50 the switch was on while any category sent push, and turning it off or on changed every category's push (Phase 11). Since CLI-50 it is `pushEnabled`, sent alone, as on iOS.

---

### G62. Several notification changes at once can undo each other
- [x] Fixed: the backend now writes only the flag sent, so changes at once no longer undo each other there. Both apps send each switch's flag alone, with nothing queued (iOS CLI-17 aacaff4; Android CLI-50, 2026-12-26). Android also numbers its requests so a slow older answer never shows over a newer one; iOS can still do that (plan D48).

**Where:** `Views/Profile/NotificationsSettingsView.swift:175–186`; backend `NotificationPreferencesService.updateCategoryPreference`

**Problem:** Each switch fires its own request at once, and the master switch fires one per category. The server reads the account, changes one category and writes the whole preferences document back, so two requests at once can each write over the other's change. On screen, every answer replaces the whole list, and a refusal restores the row by an index taken before the request, so a slow answer can undo a later change.

**Fix:** Send changes one at a time, keeping later changes showing until their own answer; on the backend, update the one category in place.

**Android:** Until CLI-50 it sent one change at a time, in order (Phase 11). Since CLI-50 changes go at once from the application scope; a change shows until its own answer, a refusal puts back only that change, and an answer older than one already taken confirms only its own switch (plan D48).

---

### G63. Collection Insights never loads
- [ ] Fixed

**Where:** `Views/Profile/CollectionInsightsView.swift`; `Service/ServiceLocator.swift:46–53`

**Problem:** `profile_collection_insights_enabled` is on by default (the backend's `FeatureFlagService`), so every account sees the row. The screen fetches `GET /v1/users/me/collection/insights`, which the backend doesn't have, so it always shows an error. The iOS repo's own reconciliation prompt (EXP-009) names this and prefers working the numbers out from the library.

**Fix:** Work the insights out from the library the app has already loaded, or hide the row until the backend has the endpoint.

**Android:** Works them out from the library: the total of real appraisals (the `DEFAULT` placeholder isn't counted, and the screen says how many items the estimate covers), formats, genres by each title's first genre, and the most valuable copies in place of "rarest", since the server keeps no rarity (Phase 11).

---

### G64. Invite Friends calls an endpoint the backend doesn't have
- [ ] Fixed

**Where:** `Views/Profile/ReferralView.swift`; `Service/ServiceLocator.swift:55–62`

**Problem:** The backend has no referral endpoint or codes. The flag is off by default, so the row is hidden, but any account it's turned on for gets a screen that always fails.

**Fix:** Hide the row until the backend has referrals (iOS's EXP-009 says the same).

**Android:** No Invite Friends, whatever the flag says (Phase 11).

---

### G65. One incomplete review breaks the Seller Dashboard
- [ ] Fixed

**Where:** `Models/Profile/SellerDashboardDTO.swift:14–17`; `Views/Profile/SellerDashboardView.swift:38`, `:86`

**Problem:** The backend sends a review's name, comment and date as null when it has none (`SellerDashboardService`), but iOS requires all three, so one such review fails the whole dashboard. Dates are bare days (`2026-05-19`), shown as is. A seller with no ratings reads "0.0", and the revenue's period (`last_30_days`) isn't shown.

**Fix:** Make the three optional, format the date, show "—" for no rating, and label the revenue's period.

**Android:** Does all four (Phase 11).

---

### G66. Nothing sends notifications
- [x] Fixed for push: the backend sends through APNs and FCM and reads the preferences (DEC-11, EP-084 to EP-087), and both apps register (iOS CLI-17; Android CLI-50, 2026-12-26). Delivery waits on OPS-25. Category email and the Seller Dashboard's zeros are unchanged.

**Where:** backend; no push sender, device-token endpoint or reader of `NotificationPreferences`

**Problem:** Found reading the backend for Phase 11; not an iOS issue. The preferences are stored and never read: the backend has no push service (no FCM or APNs, no device registration) and sends no category email. Neither app registers for push. Nothing writes seller reviews or moves an order to completed either, so the Seller Dashboard reads zero.

**Fix:** A push service with device registration, and senders that read the preferences, when notifications are wanted.

**Android:** Stores the choices only; no FCM or notification permission until the backend can send (plan Q11, Phase 11).

---

## ANDROID_BLUEPRINT.md corrections

`ANDROID_BLUEPRINT.md` (in the iOS repo) disagrees with the iOS source in ways that would break a port built only from the blueprint. The Android port follows the iOS source. Fix the doc if it will be reused.

| Blueprint says | iOS source actually does |
|---|---|
| JSON keys `deviceId`, `userId` (auth requests/responses) | `deviceID`, `userID` |
| Enum raw values in camelCase (`likeNew`, `uhd4k`, `pendingPayment`, …) | SCREAMING_SNAKE: `LIKE_NEW`, `FOUR_K_ULTRA_HD`, `PENDING_PAYMENT`, `UNDER_REVIEW`, `NOT_AS_DESCRIBED`, `FULL_REFUND`, … The backend agrees everywhere since its DEC-17 (2026-10-31); before, orders were lowercase (`pending`, `sale`, `bluray`) and disputes camelCase (`underReview`, `notAsDescribed`, `fullRefund`); see G55, G56 |
| `isDefault`, `isCurrent`, `isCanceled`, `isCompleted` as JSON keys | Wire keys are `default`, `current`, `canceled`, `completed` |
| MFA verify errors: 400 / 401 / 429 | 401 (`invalid_mfa_challenge` / `invalid_mfa_code`), 403 (`mfa_challenge_locked`), 410 (`mfa_challenge_expired`) |
| `GET /v1/users/inventory/media` returns a list | Returns the paginated envelope `{items, page, totalPages, totalItems}`; the add/remove/update/seasons endpoints return bare lists |
| Media `id: Int`; items told apart by `media_type` | `id: String`; told apart by shape (movie then TV); recommendation arrays are decoded leniently (bad items skipped) |
| `X-Flyk-Source: discover.popular_movies`, … | `recommendation.popularMovies`, `recommendation.topRatedTV`, …; library calls send `library.detail` |
| §13.2 `ImpressionBatcher` flushes at 10 events; `RowImpression` has no `clientTs` | Flushes at 50 rows, 30 s after the first waits, on leaving Discover and on going to the background; a 404 switches impressions off for the launch. Each row carries when it was seen (`clientTs`) |
| Library request DTOs undefined | `{mediaItemFlyksID, format, condition, ownedSeasons?, selectAllSeasons}`, `{mediaInventoryItemID, …}` |
| Missing endpoints | `GET /v1/media/{flyksId}`, `GET /v1/media/tv/{flyksId}/seasons`, `POST /v1/telemetry/impressions`, `GET /v1/search/barcode`, `POST /v1/media/submissions`, `GET /v1/media/poster`, `GET /v1/media/detailImage` |
| `UserProfileDTO.displayName` optional | Required |
| `SellerReviewDTO.rating: Double`; `OrderTimelineEntry.date` optional | `Int`; required (the backend does send a null `date`, as the blueprint has it; G55) |
| Membership tiers unspecified | Hard-coded client-side (`MembershipTierInfo.allTiers`); `changePlan` sends the tier lowercased |
| Pagination `hasMore = page < totalPages - 1` | `page < totalPages` |
| `OrderDetailDTO.rentalInfo` nested object | The backend sends `rentalStartDate`, `rentalDueDate`, `lateFeePerDay` at the top level (iOS reads the nested object too, G55) |
| Order filters All / Purchases / Rentals and All / Active / Completed | iOS: Purchases / Rentals only. The backend filters by `SALE` / `RENTAL` (since its DEC-17; `purchase` / `rental` before) and by one status at a time, so "Active" can't be asked for |
| Rental extension and dispute messages, accept and escalate endpoints | The backend has none of them (G58) |
| Collection insights and referral endpoints (§16) | The backend has neither (G63, G64) |
| Notifications: a master push toggle; FCM in scope (Q11) | The backend can't change `pushEnabled` (G61) and sends nothing (G66) |
| Optional request fields sent as `null` | Omitted entirely (`trustToken`, `note`, `rememberDevice` only when true, etc.) |
| MFA challenge: method-specific subtitle; 6-digit numeric field that auto-submits | One fixed subtitle; one free-text field that also accepts backup codes; submit by button / keyboard action only |
| Backup-code alert: "You have X backup codes remaining…" | Shown after every backup-code sign-in; three messages (0 / 1–2 / 3+); "Go to Security" only when ≤ 2 remain |
| Palette hex: Surface `#FDFDFA`, Brass `#C7A454`, Jade `#26A696`, NavBar `#0D1220` | `DS` values convert to `#FCFAF5`, `#C7A354`, `#26A699`, `#0D121F` |
| Textile texture ≈4% diagonal hatch; ink-paper is an emboss effect on heading text | Textile is grain + weave at ~1–2% effective opacity; ink-paper is a mottled-paper texture on the navy `TopBand`, not a text effect |
| `DecoTextField` 18dp corners, brass leading icon, 15sp text | 14pt corners, ink-55% icon, body (17pt) text, 6% drop shadow |
| `DecoCTAButton` filled brass with cream text; danger is filled red | Tinted fill (15%) with a 55% outline and tint-colored text; danger is ember (orange) |
| `DecoButton` outline-only, 14dp corners; `DecoCard` 18dp corners with an ink border | `DecoButton` canvas fill, 2pt corners, ≤128pt wide; `DecoCard` 12pt corners with a brass-35% border |
| `DecoSectionHeader` serif with ink rules, rules on by default | Brass caption text, brass rules, rules off by default, optional subtitle |
| `DecoAuthScreen` centers content vertically | Top-aligned scroll under the wordmark |
| `AsyncPosterImage` shimmer placeholder; plain Coil load | Cream-to-jewel gradient with a film icon and spinner; retries 202/404 (2, 4, 8 s, then once after 30 s); 204 = no poster |
| `TopBand` is three thin rules; wordmark reads "FlykPicks" | `TopBand` is an 84pt navy ink-paper band plus ink/brass/ink rules; the wordmark reads "FLICK PICKS" |
| `HeaderStats` 28sp serif numbers | Title3 (20pt) semibold sans |
| Genre rows: `DecoSectionHeader` + 12dp spacing | Header "GENRE · N titles … See All", brass rules, 24pt poster spacing; search posters 130pt wide, library 160pt |
| Toasts last 3 s, rounded rectangle | 2 s, ink capsule with a brass checkmark |
| `NavRow` has an optional badge | No badge; a row without a destination ("Appearance") is muted with no chevron |
| `ProfileHeaderCard`: avatar, display name, email, member since; an `AppearanceScreen` placeholder | Avatar, public name, role chips and membership tier, with an edit button; the profile is fetched only while the header flag is on. No Appearance screen |
| Tab bar: navy (`NavBar`) background, cream-50% unselected items, "Search" label | Ink background, brass-25% top hairline, brass-45% unselected, label "Discover" |
| Routes `library/detail/{itemId}`, `mfa_setup/{method}`, `trusted_devices` | Library detail is keyed by title id and pushes a TV-season screen; MFA setup takes no method; trusted devices are a section of Active Sessions; Change Password and File Dispute are pushed screens |
| Every tab keeps its back stack | Leaving the Discover tab resets it (`searchScreenState.reset()`) |
| Login rate-limit countdown "Try again in X:XX" | "Try again in Ns" (whole seconds), the same on registration, recovery and resend |
| Forgot password: OTP step has a resend | No resend on the code step; going back to the email step sends another code |
| MFA reset: only 429 is shown | Any error is shown (429 is the only one the server is expected to return) |
| Auth methods (`register`, `requestOTP`, …) live on `AuthViewModel` | iOS `AuthStore` has them as pass-throughs, but each screen holds its own state |
| `DecoFrame`, `DecoSelectorButton`, `PosterHeaderView` are components to build | iOS defines them but no screen uses them |
| MFA setup takes a method; Trusted Devices is its own screen | One setup screen with SMS and authenticator cards; trusted devices and sessions share the Devices screen |
| MFA errors by status (400 / 404 / 409 / 429) | The backend's MFA-10 table: one code per rejection (`invalid_code`, `invalid_password`, `last_method_cannot_disable`, …), message = the code, 429s carry `nextAllowedAt` |
| `androidx.biometric` in the stack | iOS uses no biometrics |
| `GET /v1/users/inventory/media` is one call | It is paged (20 a page by default, 100 at most); read every page |
| `updateItem` is optimistic | iOS waits for the server's list on an edit; only removal is optimistic. Android does both optimistically (plan D29) |
| `EditLibraryItemSheet`: "same layout as `AddToLibrarySheet`" | Its own sheet: header card, Format and Condition menus, Save, "Remove from library" behind a confirmation, Cancel |
| Library detail is one screen, unspecified | A title screen (backdrop, overview, copies, seasons) that pushes a season screen where seasons are added to and taken off copies |
| Discover rows: popular rows first, inventory and search-history rows hidden when empty, titles "Popular Films", "From Your Collection", "Based on Your Searches" | All eight rows always shown, in the order Because You Own It · Movies, Based on Searches · Movies, Because You Own It · TV, Based on Searches · TV, Popular Movies, Top Rated Movies, Popular TV, Top Rated TV; an empty row says "Nothing to show yet." |
| A stale recommendation row reloads the next time the screen appears | It reloads at once (once the first load has finished) |
| Empty search: "No results for "{query}"" | "No results found" / "Try a different title" |
| `SearchItemDetailScreen`: top app bar, poster header, rating and language chips, genre tags, a seasons list, an "already in library" state | TopBand with Back, backdrop, title, "release date • genres", type chip, "Overview:", "Add To Inventory"; seasons only in the add sheet; no owned state |
| `AddToLibrarySheet`: selector-button grids, season toggle buttons, "Add to Library" CTA | Format and Condition menus; an "All Seasons" switch, or pick seasons → confirm → a format and condition per season; Save / Not now; one add request per format and condition |
