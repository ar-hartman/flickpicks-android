# FlykPicks Backend — Gaps and Open Items

**44 open items that matter to the apps: 8 block a launch (B3, B18, B21, B32, B33, B39–B41), 14 will hit users or clients soon, and 22 can wait. 34 are the backend's to fix. Android is making four fixes of its own (H1–H4) and needs a call on a fifth; 12 decisions are open ([section G](#g-decisions-needed)).**

**For the backend owner.** While porting the iOS app to Android, we checked the backend source for every route the app calls. This document collects what we found missing, broken or still open in the backend, plus the open items in the backend's own trackers that affect a launch. Each item says what Android does about it today, and [section H](#h-what-android-is-changing) lists the fixes Android is making on its side, so it's clear which side has to act.

**Snapshot.** Backend: commit `548d600` plus the uncommitted DEP-23 to DEP-25 work, as of 2026-10-17 22:13. Android: Phases 1–13 built, as of 2026-10-18. Both are moving, so check an item against the code before acting on it.

**How to read it**
- **Acts** says who has to do something: **Backend**; **Android** (a fix on our side, in section H); **Both**; **Clients** (feature work in the apps, not scheduled); **Decision** (needs a call before anyone builds; section G).
- **Tracked in:** DEP-nn, MFA-nn, INV/DIS, H/D/P and §8 point to the backend's docs (`docs/DEPLOY_READINESS_PLAN.md`, `docs/MFA_PRODUCTION_PLAN.md`, `docs/INVENTORY_DISCOVERY_RECOMMENDATIONS.md`, `docs/admin/OPEN_CALLOUTS.md`, `docs/BACKEND_SPEC.md` §8). G-numbers are items in `ios-gaps.md` in the Android repo, which lists bugs found in the iOS app, several of them caused by backend behavior. "Plan" is the Android repo's `IMPLEMENTATION_PLAN.md`. Items the backend's docs mark done are left out.
- *(verified)* means the item was checked in the backend code; the rest come from the backend's docs. What Android does was read from its code, not run on a device.
- **Priority:** **Launch** blocks a production deploy or the app going public · **Soon** users will hit it, or a client has to change · **Later** scale, hygiene, or a decision that can wait.

## Summary

| # | Pri | Gap | Acts | Tracked in | Android today |
|---|---|---|---|---|---|
| **A. Backend changes the Android app has to follow** ||||||
| [B1](#b1) | Soon | `/v1/media/poster` is gone; `posterUrl` is now an absolute CDN URL or null | Android | DEP-24 | Fixed 2026-12-21 (H1, with CLI-24) |
| [B2](#b2) | Soon | Some errors aren't the standard envelope; Android shows the raw body as the message | Both | DEP-31, DEP-12 | Shows raw JSON (H2) |
| [B3](#b3) | Launch | The planned marketplace switch; no client can list or buy anyway | Decision | DEP-07 | Rows hidden: their flags default off |
| [B4](#b4) | Soon | A 429 shows developer text; a rejected password on reset reads as a bad link | Both | DEP-19, 20, 22 | Wrong messages (H3, H4) |
| [B5](#b5) | Later | Shipped routes no client uses: barcode voting, email MFA, primary factor, edition overrides | Clients | DEP-16, MFA-09, MFA-13 | Not built |
| **B. Features the apps show that the backend doesn't have** ||||||
| [B6](#b6) | Soon | No payouts / Stripe Connect | Backend | G53 | Left out |
| [B7](#b7) | Later | No billing history | Backend | Plan Phase 9 | Left out |
| [B8](#b8) | Soon | No rental extension; disputes can't be messaged, resolved or escalated | Backend | G58, §8 | Left out |
| [B9](#b9) | Soon | No collection-insights endpoint, though its flag is on by default | Decision | G63 | Worked out on device |
| [B10](#b10) | Later | No referrals | Backend | G64 | Left out |
| [B11](#b11) | Later | No bug-report endpoint | Backend | G39 | Opens an email |
| [B12](#b12) | Soon | No push at all; `pushEnabled` can't be changed | Backend | G61, G66 | Fixed (DEC-11); app built 2026-12-26 (CLI-50); delivery waits on OPS-25 |
| [B13](#b13) | Later | No per-season episodes or cast | Backend | G29 | "Coming soon" cards |
| [B14](#b14) | Later | No per-genre list or paging on recommendation rows, so "See All" can't work | Backend | G18, DIS-6 | Plain label |
| [B15](#b15) | Later | No way to change an account's email (the old service method was deleted) | Backend | §8, DEP-21 | — |
| [B16](#b16) | Later | No pricing source: every appraisal is the `DEFAULT` placeholder; no rarity | Both | INV-3 | Excludes `DEFAULT`; doesn't send the scanned UPC (H5) |
| [B17](#b17) | Later | Backdrops still stream from TMDB through the app on every view | Both | DEP-24 residual | — |
| **C. Marketplace logic not built (deferred since 2026-07-18)** ||||||
| [B18](#b18) | Launch | Plan changes and orders take no payment | Backend | DEP-07, §8 | Screens work, nothing charges |
| [B19](#b19) | Soon | Orders never advance, so no order can be disputed; nothing writes reviews; no title | Backend | G55, G66, §8 | Dispute picker always empty |
| [B20](#b20) | Later | Tax, fees, shipping and `Listing.quantity` are inert | Backend | §8 | — |
| [B21](#b21) | Launch | Listing update mass-assignment; Stripe placeholder key and echoed errors | Backend | DEP-35, DEP-07, DEP-15 | — |
| [B22](#b22) | Later | Roles mostly unenforced; renter standing never read; `incidentHistory` never read | Backend | §8, H-05 | — |
| **D. Bugs in endpoints that exist** ||||||
| [B23](#b23) | Soon | Orders and disputes list oldest first; a second dispute is accepted; a failed insert answers 201 | Backend | G60 | Can't fix on the client |
| [B24](#b24) | Soon | Concurrent notification changes overwrite each other | Backend | G62, B26 | Fixed; sends at once since 2026-12-26 (CLI-50) |
| [B25](#b25) | Soon | One detail view is counted two to four times | Decision | G36 | Same counts as iOS |
| [B26](#b26) | Soon | Whole-account saves undo concurrent writes (e.g. unblock an account) and hide failed writes | Backend | DEP-21 residual | A failed add looks like no change |
| [B27](#b27) | Later | Detail image answers 404 for titles cached from the tail of a page | Backend | DEP-24 residual | Backdrop placeholder |
| [B28](#b28) | Later | Session and password edge cases | Backend | DEP-03, 04, 13 | — |
| [B29](#b29) | Later | A barcode's first submitter fixes its format; edition text is narrowed to an enum | Decision | §8, G49 | Sends Blu-Ray by default |
| [B30](#b30) | Later | Order 409s have no codes, so clients match message wording | Backend | G12 | Order creation unused |
| [B31](#b31) | Later | Admin views don't show the email MFA factor | Backend | §8 | — |
| **E. Security and privacy** ||||||
| [B32](#b32) | Launch | JWT secret and TMDB token in git history need rotating | Backend | DEP-01 | — |
| [B33](#b33) | Launch | Account deletion is a soft disable and purges nothing (an admin purge exists) | Backend | DEP-39, EP-A027 | In-app deletion calls it |
| [B34](#b34) | Soon | `searchHistory` kept forever; usage log keeps IPs 90 days; telemetry retention open | Backend | D-04, DEP-20 | Privacy labels |
| [B35](#b35) | Later | Token hygiene: shared signing key, full JWTs stored, trust kept on replay | Backend | DEP-32, 33, 13, 02 | — |
| [B36](#b36) | Later | No "password changed" email; response time reveals registered emails | Backend | DEP-04, 03, 21 | — |
| [B37](#b37) | Later | Unthrottled barcode submissions spend TMDB quota; JSON bodies uncapped; IPv6 | Backend | DEP-16, 19, 20, 05 | — |
| [B38](#b38) | Later | CORS credentials and missing security headers | Backend | DEP-34, DEP-37 | — |
| **F. Ops and deploy readiness: nothing has been deployed** ||||||
| [B39](#b39) | Launch | First deploy: DocumentDB, S3/CloudFront, the stacks, never run | Backend | DEP-06, 09, 12 | No dev API to test against |
| [B40](#b40) | Launch | SES and Twilio never verified live; spend alerts and DNS outstanding | Backend | MFA-18, 19, 20 | — |
| [B41](#b41) | Launch | No structured logs, request ids, alarms or tested backups | Backend | DEP-29, MFA-22 | — |
| [B42](#b42) | Soon | No load test; search uncached; per-task state | Backend | DEP-26, 27, 28 | — |
| [B43](#b43) | Later | Repo and doc hygiene; `SCHEMAS.md` wrong about login failures | Backend | DEP-31, 36, 38 | — |
| [B44](#b44) | Later | Admin-backend callouts | Backend | H-02, D-01, D-02, P-03, D-05 | — |
| [G](#g-decisions-needed) | — | Decisions needed | | | |
| [H](#h-what-android-is-changing) | — | What Android is changing | | | |

---

## A. Backend changes the Android app has to follow

### B1
**`/v1/media/poster` is gone; `posterUrl` is now an absolute CDN URL or null.** *(verified)*

DEP-24 (2026-10-17) copies posters into S3 behind CloudFront. A catalog item's `posterUrl` is now e.g. `https://cdn.flickpicks.app/posters/w342/abc.jpg`, or null when TMDB has no poster. A poster not copied yet answers 403 from the CDN; the backend says to show the placeholder and try again the next time the tile appears. `GET /v1/media/poster` is now matched by `/v1/media/{flyksId}` with the id "poster" and answers 404 (`MediaController`, comment above `getMediaItem`).

**Android today:** `image/PosterLoading.kt` `posterRequestUrl` resolves an absolute `posterUrl` correctly, but when `posterUrl` is null it falls back to `v1/media/poster?flyksId=…`. That now 404s, and `PosterNetworkClient` treats 404 as "pending": it retries at 2, 4 and 8 s, then the UI tries once more after 30 s. So every title without a poster costs several wasted requests each time it's shown. A 403 isn't in the pending codes, so it fails to the placeholder, which is what the backend asks for.

**Android fix (H1):** drop the fallback (null `posterUrl` = placeholder), drop 404 from `POSTER_PENDING_CODES`, remove the dead `/media/poster` skip in `TelemetryInterceptor`, and update the tests and the G25 note in ios-gaps.md (the fix there is moot now). The CDN already gets neither the token nor the telemetry headers: the image client's `TelemetryInterceptor` and `AuthInterceptor` only add them on the API's origin (`ApiClient.imageClient`). **Nothing needed from the backend.** iOS needs the same change; DEP-24 already flags it as breaking for iOS.

**Done 2026-12-21 in both apps (H1, with the backend's CLI-24):** posters and the detail backdrop load only from `posterUrl` and `backdropUrl`, and a null one shows the placeholder with no request. `PosterLoading.kt` is replaced by `image/CatalogImages.kt`: since DEC-13, a 403 is asked again after 1, 2 and 4 s, then on the next appearance (CAT-10), and nothing else is retried. The `/media/poster` skip is gone from `TelemetryInterceptor` (and from iOS's `APIClient`). The G25 note in ios-gaps.md is marked moot.

### B2
**Some errors aren't the standard envelope, and Android shows the raw body as the message.** *(verified)*

The backend's envelope is `{timestamp, status, error, code, message}`. Exceptions (DEP-31): `SessionController` (every route), `TrustedDeviceController` (e.g. `404 {"error": "trusted_device_not_found"}`), the caller-context failure on `/v1/users/changePassword`, and `/v1/users/changeLostPassword`, whose token checks answer `{"error": "recovery_token_required" | "invalid_recovery_token" | "recovery_token_expired" | "recovery_token_consumed"}`. The deprecated `/v1/auth/*` stubs answer `{"error","message"}`. Behind WAF, a refused request gets a 403 from the load balancer, not JSON (DEP-12). Tomcat answers some malformed paths with an HTML page (DEP-15).

**Android today:** `ApiErrorMapper.httpError` returns `ApiError.Http(status, body, null)` when the body has no `code`, and `Http.userMessage` is that body. So revoking a session that's already gone shows `{"error":"…"}` on the Devices screen (`DevicesViewModel` displays `userFacingMessage`). The lost-password screen is safe because it maps by status and never shows the body (but see B4). From reading the code; not run.

**Fix:** backend: delete the catch blocks (DEP-31 says the handler already maps `ResponseStatusException`), convert the lost-password errors to the envelope with their current strings as `code`s, and delete the v1 stubs. Android (H2): never show a body that didn't parse as the envelope; fall back to a status-based or generic message. Android's fix covers the load balancer's 403 and Tomcat's HTML page too, which the backend can't easily change.

### B3
**The planned marketplace switch, and screens that can't be used yet.** *(verified: the switch isn't built yet)*

DEP-07 (P0) puts listings, orders, payment methods, membership, disputes and the seller dashboard behind `marketplace.enabled`, default off, answering 404, because today any user can set a paid tier for free and "buy" any listing without paying (B18). The switch doesn't exist yet in the code. Android Phases 9–11 built Membership, Payment Wallet, Orders & Rentals, Disputes and Seller Dashboard against these routes.

**Even with the marketplace on, those screens can only be empty.** Neither app can create a listing or place an order: no client calls `/v1/listings/*` or `/v1/sellers/{id}`, and Android's `OrderService.createOrder` exists but no screen calls it (iOS has checkout scaffolding but no listing screen). So no Android user can ever have an order, a dispute or a sale. Orders also never move past pending (B19), which on its own blocks every dispute.

**The rows are already hidden by default.** *(verified)* Each of those screens is behind a profile flag (`profile_payment_wallet_enabled`, `profile_shipping_address_enabled`, `profile_membership_enabled`, `profile_order_history_enabled`, `profile_disputes_enabled`, `profile_seller_dashboard_enabled`). The backend's `FeatureFlag` defaults all six to false, and Android reads a missing flag as false, including before its first fetch. So with default flags no Android user sees them. The risk is the two switches disagreeing: turning a row's flag on while DEP-07's switch is off shows a row whose screen fails on a 404. **Backend ask:** when DEP-07 lands, have `marketplace.enabled` force those six flags off (and Addresses, which DEP-07 doesn't list, if it's covered).

**Needs a decision:** does the marketplace ship at launch? If not, Android needs no change. If it does, the clients need listing, browse and checkout screens first, and the backend needs B18 and B19.

### B4
**New statuses: checked against Android's code; two need a change.** *(verified)*
- **`503 server_busy`** with `Retry-After: 2` from login, registration and the password routes when Argon2 permits run out (DEP-22). Fine: Android shows the envelope's message, "The server is busy; try again in a moment", and ignores `Retry-After`, which the wording covers.
- **`429 rate_limited` shows developer text.** On search, the eight recommendation rows, `/v1/media/detailImage` and `/v1/media/tv/{id}/seasons` (DEP-20), the message is `"Too many requests. <bucket> allows <n> a minute; retry after the time in Retry-After."` (`RateLimiter`). `ApiError.RateLimited.userMessage` prefers the server's message, so search shows that sentence, and `RecommendationsStore` puts it in every Discover row that failed. The detail backdrop and seasons fail quietly to placeholders. **Fix:** backend: a message written for users, or none; Android (H4): its own wording for 429s outside the auth screens (it already has one, "Too many attempts. Please try again shortly.", but only as the fallback). Either fix alone stops users seeing the sentence; iOS would need the backend's.
- **`400 password_breached` reads as a bad link on reset.** Every path that sets a password checks it (8–128 characters, then the breach list; DEP-19) and answers a 400 envelope. Registration and Change Password show the server's message, which reads well. Lost-password reset doesn't: `AuthService.changeLostPassword` maps every 400 to `RecoveryTokenMissing`, "Missing recovery token — please restart." The backend checks the password *before* it spends the token, precisely so the user can pick another. Android stays on the password step, where trying another password would work, but tells the user to restart and never says what was wrong with the password. A missing token is never the cause, since the app always sends one. **Fix (Android, H3):** on a 400 with an envelope `code`, show the server's message; keep the restart message for the bare `{"error": "recovery_token_required"}`. Nothing needed from the backend, though B2's change to the envelope would make the two cases easier to tell apart. Android also doesn't check the 128-character maximum before sending (`ForgotPasswordFlow.MIN_PASSWORD` is its only rule).

### B5
**Shipped routes no client uses.** *(verified: the route diff below)*
- **Barcode voting, flagging and alternatives.** The lookup returns `{item, status, votes, votesAgainst, alternatives, yourVote}`; `POST /v1/search/barcode/votes` and `/flags` exist (EP-029c/d). The backend's answer to wrong mappings (DEP-16) depends on clients offering these. Android reads `item` only (Plan Phase 12, "Not built").
- ~~**Email as an MFA factor** (`/v1/users/me/mfa/email/{enroll,resend,verify}`, MFA-13). Neither app offers it at setup (G45), though both can show and disable it.~~ Built in both apps 2026-12-23 (backend CLI-07 iOS, CLI-45 Android; user: "email should be another mfa type"): the setup screen's first card.
- ~~**Choosing the primary factor** (`PUT /v1/users/me/mfa/primary`, MFA-09). Login challenges the primary factor first (MFA-09, done), so an account with several factors always gets the default order (email last) and can't change it from either app.~~ Built in both apps 2026-12-23 (same items): "Code at Sign-In" on Security, shown with two or more methods on.
- **Inventory:** per-copy edition overrides (`PUT …/inventory/media/edition`: edition type, studio, region, disc count, out of print), `POST …/seasons/removeAll`, and `GET …/inventory/media/{id}`. Android doesn't need the last two: it removes the unit to give up a series, and reads the library a page at a time. `add` also takes a `upc` that records the exact release; Android doesn't send it after a scan, so scanned copies aren't tied to their edition. H5 proposes sending it, pending decision 12.
- **The marketplace's own routes** (listings, seller profiles; see B3).

**Route diff (2026-10-18).** Every route in `api/endpoints/*.kt` and `image/PosterLoading.kt` was compared with the `@*Mapping`s under `controller/`, with query parameters, body field names and enum spellings. Everything Android calls exists and matches, except the gaps already listed: `/v1/media/poster` (B1), payout (B6), billing history (B7), rental extension and dispute actions (B8), collection insights (B9), referral (B10). Spot checks that hold: `deviceID`; `mediaInventoryItemID` on update (the DTO's getter is `getItemID()`, but the field annotation wins); order filters `purchase`/`rental` and lowercase statuses; dispute values in camelCase both ways (both replaced by the enum names on 2026-10-31, backend DEC-17); lowercase plan tiers; `canceled` and address `default` from `is…` getters; `current` on sessions and trusted devices; multipart part `avatar`; uppercase notification categories.

## B. Features the apps show that the backend doesn't have

### B6
**No payouts or Stripe Connect.** *(verified)* `GET /v1/users/me/payout/status` is a 404; iOS's wallet fails as a whole because of it (G53). Android leaves the section out. Needs a backend design if sellers are to be paid.

### B7
**No billing history.** *(verified)* No endpoint, and plans take no payment (B18). Android leaves it out; iOS shows "No billing history yet."

### B8
**No rental routes and no dispute workflow.** *(verified)* No extend-rental, and no dispute message, accept, escalate, resolve or deny routes. Every dispute stays open forever (G58, BACKEND_SPEC §8). Android leaves all four actions out; the service calls stay unused.

### B9
**No collection-insights endpoint** *(verified)*, though `profile_collection_insights_enabled` is on by default (G63). Android works the numbers out from the library. Decide whether the backend should own this (it would need appraisals, B16, to mean anything).

### B10
**No referral endpoint or codes** (G64). *(verified)* Flag off by default; Android never offers the row.

### B11
**No bug-report endpoint** (G39). *(verified)* Android opens an email to support.

### B12
**No push notifications at all.** *(verified: no push library in `pom.xml`, and `PatchNotificationPreferenceRequest` is just `{category, push, email}`)* No FCM/APNs sender, no device-token registration, no category email, and nothing reads `NotificationPreferences` (G66). The PATCH takes one category's `push`/`email` and can't change `pushEnabled`, so it always reads true (G61). Android stores the choices only, with no FCM (plan Q11).

**Fixed** by the backend's DEC-11: APNs and FCM senders, device registration (EP-084 to EP-087), and an EP-070 PATCH that takes `pushEnabled`. Android built its half on 2026-12-26 (CLI-50, plan Q11): FCM token registration, the master switch as `pushEnabled`, channels, the permission and the test push. Delivery waits on the Firebase project and the app's `google-services.json` (OPS-25).

### B13
**No per-season episode or cast data.** *(verified)* Only `/v1/media/tv/{id}/seasons` summaries (G29).

### B14
**No per-genre list and no paging on recommendation rows** (DIS-6) *(verified)*, so "See All" on genre rows has nothing to open (G18).

### B15
**No way to change an account's email.** *(verified)* There's no route, and since DEP-21 no service method either: `UserService.updateEmail` was deleted because nothing called it and it left `normalizedEmail` and the verification state behind (comment at `UserService.java:450`). §8 still describes the old method. A route needs a targeted, conditional write that changes `email` and `normalizedEmail` together and clears `emailVerifiedAt` in the same write, since the email MFA factor depends on it.

### B16
**No pricing source.** *(verified: `AppraisalService`)* PriceCharting was removed 2026-09-20; every appraisal is the flat placeholder with `appraisalSource: DEFAULT` (INV-3). `EBAY`, `INTERNAL` and `MANUAL` are modelled but not built. No rarity data either (G63). Android leaves `DEFAULT` out of value totals and says how many items the estimate covers. Appraisals are stored per release (per UPC), and Android doesn't send the scanned UPC when it adds a copy (B5), so even with a pricing source a copy added from the app would get the placeholder. H5 proposes sending it after a scan (decision 12); copies added from search have no UPC and would stay on the placeholder.

### B17
**Backdrops stream from TMDB through the app on every view** (`/v1/media/detailImage`, rate limited; *verified*, the controller's comment says nothing caches it). The poster storage from DEP-24 could hold them, but that needs a URL field in the DTO and a client change (DEP-24 residual). It also lacks `Cache-Control` and `nosniff` (DEP-37).

## C. Marketplace logic not built (deferred since 2026-07-18)

### B18
**Nothing takes payment.** *(verified: `MembershipService.changeTier`, `OrderService.buildOrder`)* `POST /v1/users/me/membership/change` sets any paid tier free; `POST /v1/users/me/orders` flips a listing to sold or rented with no charge, so one script can empty the marketplace (DEP-07, P0).

### B19
**Orders never move and nothing writes reviews.** *(verified)* Orders are created at `PENDING_PAYMENT` and stay there; no route advances them to shipped, delivered or completed (§8). Nothing writes seller reviews or completes orders, so the Seller Dashboard reads zero (G66). Creating an order records no title or thumbnail (`setItemTitle(null)`), and no format or condition when the copy can't be found (G55).

**So no order can be disputed.** Both apps follow iOS's rule that only delivered orders can be disputed: Android's "File Dispute" shows on delivered orders only, and the picker on the Disputes screen asks for `status=delivered`. No order is ever delivered, so the button never shows and the picker is always empty. The backend itself takes a dispute on any of the buyer's orders. Either the backend advances orders, or the clients relax the rule (which would let a user dispute an order that hasn't shipped).

### B20
**Tax, fees, shipping cost and labels always read zero or null; `Listing.quantity` is never read or written** (§8). *(verified for orders: `buildOrder` sets each to zero or null, "out of scope")*

### B21
**Before the marketplace is turned on:** *(verified)* listing update copies `featured`, `viewCount`, `status` and `deleted` from the seller's body (DEP-35); `stripe.secretKey` defaults to `sk_test_placeholder`; Stripe's messages are echoed to clients as `stripe_error: …` (DEP-07, DEP-15). stripe-java 25.3.0 is old. The listing copy is at `ListingService.java:101–104`, and the key default is at `application.yml:499`.

### B22
**Authorization and model leftovers** (§8): the role check exists but is barely used (*verified*: outside the admin surface, `hasRole` appears only in `DisputeController` and `ListingService`), so most protected routes take any account; the renter trust standing is computed and never enforced; the paid tier and seller reputation both have a value called `STANDARD`; a `FREE` role has no purpose. `incidentHistory` is written and never read, a latent destructive write that must be fixed before any `RentalIncident` writer (H-05).

## D. Bugs in endpoints that exist

### B23
**Orders and disputes** (G60, from the backend source in Phase 10; *re-verified*): both lists page with `skip`/`limit` and no sort, so they come back oldest first; a second dispute on an order is accepted though the spec says 409; `DisputeRepository.save` logs a failed insert and answers 201.

### B24
**Notification preferences race** (G62). *(verified)* `updateCategoryPreference` reads the account, changes one category and `$set`s the whole `notificationPreferences` field, so concurrent changes overwrite each other. Any whole-account save (B26) also writes the field back, so an inventory change that crosses a notification change can undo it. Fix with a targeted update of the one category (`$set` on the matching array element).

**Fixed:** EP-070 now writes only what it was sent (`setPushEnabled`, `setCategoryPreference`). Since CLI-50 (2026-12-26) Android sends changes at once instead of one at a time (plan D48).

### B25
**Detail views counted two to four times** (G36). *(verified)* `TelemetryRoutes` still counts `/v1/media/detailImage` as a detail view; its own comment says to remove it once clients call `GET /v1/media/{flyksId}`, which both do. A series also counts its seasons request, and a scan counts the barcode lookup before the user opens the title. Decide which requests count.

### B26
**Whole-account saves can undo concurrent writes, and hide failed ones** (DEP-21 residual). *(verified)* `UserRepository.update(User)` `$set`s every field of the account except the password hash and salt: `isBlocked`, `isActive`, `roles`, `adminPermissions`, the whole inventory, MFA state, `notificationPreferences`. `UserInventoryService` calls it on four paths and `EmailVerificationService.verify` on one. An inventory edit that reads before an admin block and writes after it writes back `isBlocked: false`, unblocking the account. Two inventory changes from two devices at once lose one of them. Same for MFA enrollment and profile edits. Fix: targeted `$set`s in `UserInventoryService` and `verify`. The backend notes it deserves its own item.

**Failures are swallowed too.** `update` logs an exception and returns null, and the inventory service ignores the return value. A failed add then answers 201 with a library re-read from the database, so Android shows the list without the new copy and no error.

### B27
**Detail image 404 for some titles** (DEP-24, "found, not fixed"; *verified* at `MediaItemRepository.java:499`): a row with no `media_images` gets an empty `MediaImagesResponse` instead of null, so `getMediaDetailImage` never fetches the image set and answers 404 for titles cached from the tail of a page. Android shows the backdrop placeholder.

### B28
**Session and password edge cases:**
- A logout that crosses a refresh can revoke the old token while the new one stays live; a refresh can relabel its session's device (DEP-13).
- Lost-password token use isn't atomic, so one token can reset twice (DEP-03). *(verified: `changeLostPassword` reads the record, checks `passwordResetConsumedAt`, then writes it, with no condition on the write)*
- If the revoke fails after a password change, the request answers 500 though the new password is in place (DEP-04).
- `POST /v1/users/delete` reads its body as a `Map` holding the password, which nothing redacts (DEP-02). *(verified)*

### B29
**Barcode release facts:** the first submitter's format, edition, distributor and season coverage stick for that barcode, and only an admin can change them (§8). Both apps send Blu-Ray unless the user changes it (G49). Edition text is narrowed to `MediaEditionType`; anything unknown becomes `OTHER`.

### B30
**Order 409s have no codes, so clients match message wording** (G12). *(verified)* The MFA half of G12 is fixed: disable answers `409 last_method_cannot_disable` or `400 invalid_password` (MFA-10; a 401 until DEC-25, 2026-10-31), and Android branches on those codes (`SecurityService`). Order creation still throws `ConflictException` with only a message, seven different ones, all with the code `conflict`, and `OrderError.map409` matches substrings as iOS does. With today's messages, "This listing is not available for purchase" (or "for rental") falls through to "This listing has been sold or removed" instead of "doesn't support that order type". Low stakes for Android, since no screen creates orders (B3). Ask for a `code` per case before checkout is built.

### B31
**Admin views don't report the email MFA factor** (§8): an email-only account looks unprotected in the security panel.

## E. Security and privacy

### B32
**Rotate the JWT secret and TMDB token in git history** (DEP-01, P0). Rotating the JWT secret logs everyone out once; do it before launch.

### B33
**Account deletion purges nothing** (DEP-39). *(verified)* `POST /v1/users/delete` deactivates the account (`userRepository.deactivate` writes `isActive` and `isEnabled`) and revokes every session. Personal data, search history, telemetry by `uidHash`, and the avatar in S3 (`avatars/<userId>/`) all stay; barcode votes outlive the account too (DEP-16 residual). App Store guideline 5.1.1(v) requires deletion, and Google Play has its own account-deletion rules (in-app plus a web link) to check before the Play listing.

Part of the work exists: the admin route `POST /v1/admin/users/{userId}/purge` (EP-A027, `UserDataPurgeService`) deletes a user's search history and telemetry. Self-deletion doesn't call it. Calling it from `deleteUser`, plus the avatar prefix and the personal fields on the account, would cover most of DEP-39.

### B34
**Retention:** `searchHistory` holds the user id beside the raw query with no TTL (*verified*: `IndexInitializer` gives it plain indexes only; D-04, which must land before the admin purge is removed, D-03). The DynamoDB usage log keeps rows keyed by client IP for 90 days (DEP-20). Telemetry retention is still an open question in the backend's design: 90 days for content and 30 for impressions, proposed but not confirmed (`DISCOVER_TELEMETRY_DESIGN.md`, open question 5). All three belong in the privacy policy and the store privacy labels.

### B35
**Token hygiene:** consumer and admin tokens share one signing key (DEP-32); full JWTs are stored in `accessTokens`, so a database dump holds live tokens (DEP-33; *verified*, and easy to misread: `JWTService` passes the raw token into `AuthenticationToken`'s `tokenHash` field, so the column called `tokenHash` holds the token itself); device trust isn't withdrawn when a rotated refresh token is replayed, a decision (DEP-13).

### B36
**Account notices and enumeration:** no email tells a user their password changed (DEP-04). Mail is sent synchronously, so response time can reveal whether an email is registered (DEP-03, DEP-21).

### B37
**Abuse limits:** barcode submissions and flags each call TMDB and aren't limited, by decision (*verified*: no `@RateLimited` in `BarcodeController`); the backend recommends counting them against the search budget (DEP-20). Votes aren't throttled (DEP-16). JSON bodies have no size cap (DEP-19). IPv6 callers could rotate within a /64 if the ALB goes dual-stack (DEP-05).

### B38
**CORS and headers:** `allowCredentials(true)` and a legacy `session-id` header that nothing uses (DEP-34, admin D-05 #3; *verified* in `WebConfig`). No HSTS yet, no `Cache-Control: no-store` on token responses (DEP-37).

## F. Ops and deploy readiness

Nothing has been deployed, and the image has never been built. That's also why there's no dev API for this port.

### B39
**First deploy** (ops halves of DEP-06, DEP-09, DEP-12; steps in the backend's `infra/README.md`): provision DocumentDB and boot staging against it (TTL indexes, collation and duplicate-key handling have only run on MongoDB); create the S3 bucket, CloudFront distribution and task-role grant (avatars and now posters); deploy the stacks. The DEP-10/11/12 work was uncommitted on a branch and needs committing before the first release tag. The app refuses to start without `TOTP_ENCRYPTION_KEY` (32 bytes, Base64) and `MFA_CODE_PEPPER` (32+ characters), and without `MFA_SMS_ALLOWED_REGIONS` when SMS uses a real provider (MFA plan, deploy-time requirements); each needs a value per environment in the secret store, and losing the TOTP key orphans every enrolled authenticator. Residuals: one NAT gateway, prod not gated on staging, no Prometheus scraper.

### B40
**Providers:** SES and Twilio never verified live (MFA-18, blocks any production deploy); Twilio spend alerts (MFA-19); SPF/DKIM/DMARC and the SES topic list (MFA-20).

### B41
**Observability** (DEP-29, MFA-22): JSON logs, an `X-Request-Id` echoed in error envelopes, ALB access logs, alarms (5xx, p99, unhealthy hosts, plus the WARN events listed in DEP-29), DocumentDB backup retention and one tested restore. `/actuator/health` doesn't check MongoDB after boot.

### B42
**Scale:** no load test (DEP-28); search calls TMDB on every request with no cache (DEP-26, DIS-7); in-memory limiters, the telemetry queue and startup backfills don't hold up with more than one task (DEP-27); Argon2 permits depend on what the JVM counts on Fargate, unchecked (DEP-22).

### B43
**Hygiene:** `/v1/auth/*` stubs (DEP-31); `target/` and `.DS_Store` tracked (DEP-36); empty README, boilerplate `HELP.md` (DEP-38); `BACKEND_SPEC_RECOMMENDATIONS.md` is superseded but kept; `Address` vs `ShippingAddress` TODO in `model/users/Address.java`; Spring Boot 4.1 OSS support ends 2027-07-31. `SCHEMAS.md` §4 says a failed login answers a bare `{"error": "invalid_credentials"}`; it has answered the standard envelope (code `invalid_credentials`) since `InvalidCredentialsException` (`GlobalExceptionHandler.java:127`). Anyone building a client from that doc would write the wrong parser.

### B44
**Admin backend** (OPEN_CALLOUTS): confirm the telemetry pipeline indexes on a live server (H-02); no way to revoke an admin permission (D-01, deferred); rollup grain decision blocks BE-11 (D-02); `registrationContext` unpinned by a test (P-03); PRD questions on CORS credentials, geo-IP and the k floor (D-05).

## G. Decisions needed

1. Does the marketplace ship at launch? Drives B3, B18–B22 and five Android screens. Shipping it means building listing and checkout screens in both apps too (B3).
2. Which requests count as a detail view (B25)?
3. Should barcode submissions count against the search budget (B37)?
4. Withdraw device trust on a refresh replay (B35)?
5. Should a bare `IllegalArgumentException` answer 500 instead of 400 (DEP-15; the backend recommends 500)?
6. `searchHistory` retention (B34) and the 90-day usage-log retention.
7. Move to Jackson 3's defaults? Changes what clients see (DEP-10).
8. Telemetry definitions, both open with the backend's client brief (`docs/IOS_TELEMETRY_INTEGRATION.md` §9). **Session boundary:** the brief says one session id per "app session (foreground run)"; both apps use one per launch. Should a new session start after some time in the background? (Plan Q15.) **`scrollDepth`:** the brief says an unscrolled row is `0`, and also that depth answers "did they see item 15?". iOS sends the furthest poster drawn (about 2 on a phone before scrolling); Android sends the furthest poster at least half shown. Which does the analysis expect? (Plan Q16.)
9. Unknown-disc format: start on "Not sure" (G49, B29)?
10. Disputes: should the backend advance orders, or should the clients drop the delivered-only rule (B19)? Moot if the marketplace waits.
11. The backend's telemetry design has four open questions (`DISCOVER_TELEMETRY_DESIGN.md`, end): is `GET /v1/media/{flyksId}` an attribution beacon or a data endpoint (1); trusting an unverified `sub` on public routes, marked `uidVerified:false` (3); retention, 90 days content and 30 days impressions (5, see B34); and whether `/v1/telemetry/impressions` is the right path (6).
12. Should Android send the scanned UPC when it adds a copy (H5)? It's what `AddToInventoryDTO.upc` is for, but it changes what the backend records; see H5.

## H. What Android is changing

Tracked in the Android repo's `IMPLEMENTATION_PLAN.md`, under "Backend follow-ups". None has started. H1–H4 need nothing from the backend; H5 waits on decision 12.

| # | For | Change | Backend |
|---|---|---|---|
| H1 | B1 | Load posters only from `posterUrl`; a null `posterUrl` shows the placeholder, with no request. Stop treating 404 as "still being generated" (it retried at 2, 4, 8 and 30 s). Remove the `/media/poster` exception in `TelemetryInterceptor`. A CDN 403 for a poster not copied yet already shows the placeholder and loads next time, as DEP-24 asks. *Done 2026-12-21 with CLI-24; since DEC-13 a 403 is also retried after 1, 2 and 4 s (CAT-10).* | Nothing |
| H2 | B2 | Never show a response body that isn't the envelope as the error message; fall back to wording chosen by status. Fixes the Devices screen, and covers the load balancer's 403 and Tomcat's HTML pages. *Done 2026-12-22 with backend CLI-05: `ApiErrorMapper.httpError` keeps a message only from an envelope with a `code`, and `ApiError.Http.userMessage` falls back to `messageForStatus` (the same sentences as iOS).* | Nothing (B2's backend fix helps iOS) |
| H3 | B4 | Lost-password reset: a 400 that carries a `code` shows the server's message (too short, too long, breached), and the user picks another password with the same link. Check the 128-character maximum before sending. "Missing recovery token — please restart" stays for the bare `recovery_token_required`. | Nothing |
| H4 | B4 | A 429 outside the sign-in screens shows the app's own wording, not the server's message. Search and the Discover rows today show "Too many requests. search allows 60 a minute; …". | Nothing (B4's backend fix helps iOS) |
| H5 | B5, B16 | *Proposed.* After a scan, send the scanned barcode as `upc` when the user adds that title. The backend then ties the copy to its release (per-release appraisal and edition), and records the add as a vote that the barcode is this title (`BarcodeVoteSource.INVENTORY_ADD`). It also overrides the format the user picked with the release's recorded one, without telling them, and does the same for a series' seasons. With B29's first-write-wins format, a wrong first submission would then spread to every later copy. | Decision 12 |
| — | Minor | Devices: label admin-portal sessions, using `SessionDTO.surface`. Today they look like ordinary devices (admin accounts only). | Nothing |

**Not changing, and why**
- **Marketplace screens (B3):** already hidden while their flags are off, which is the backend's default. Nothing to build unless the marketplace ships.
- **Disputes on delivered orders only (B19):** follows iOS; changes only if decision 10 says so.
- **Failed writes that answer success (B23, B26)** and **detail views counted more than once (B25):** can't be fixed or detected on the client.
- **Routes that don't exist (B6–B14):** those screens or rows are left out until the backend has them, as on iOS where possible.

---

## What this document didn't check

- **Not checked in the backend code:** B29, B31, B32 (needs the git history), B36, the DEP-13 and DEP-04 bullets in B28, the size cap and IPv6 parts of B37, the headers half of B38, and the ops items B39–B44.
- **Not run:** Android's side of B2 and B4 was read from its code. There's no deployed backend to run against yet (B39).
- **Response shapes:** spot-checked against `SCHEMAS.md` for profile, auth, sessions, trusted devices and catalog items. They match, apart from the stale login-failure note (B43). Android was built against the backend source, and the only DTO change since is DEP-24's `posterUrl`.
- **Older iOS-side analyses** (`GAP-ANALYSIS-FlykPicks.md`, `docs/IOS_RECONCILIATION.md`, `docs/reconciliation/` in the iOS repo, May–July 2026) were read; later backend work and `ios-gaps.md` supersede them, except for the point now in B3 that no client can list or buy.
