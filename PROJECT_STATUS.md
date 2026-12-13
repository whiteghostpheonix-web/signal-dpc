# Signal Electronics DPC — project status

Last updated: 2026-12-13

## Current production baseline
- Latest published production release before this candidate: v0.3.2 (versionCode 29).
- Current candidate: v0.3.3 (versionCode 30), pending production-signature, download, and real-device visual verification.
- Android package: `ug.co.signalelectronics.devicefinance`
- Production signing identity must remain unchanged:
  `03422e905b1781c534301a4bdb20983ce8641fa8f0b6502684cebfc4d4cc7570`
- APK delivery: Cloudflare R2 bucket `signal-dpc-apk`, served by the production Device Finance API.
- Android release workflow: `.github/workflows/android-apk.yml`
- GitHub repository: `whiteghostpheonix-web/signal-dpc`

## Current implementation status
- Customer-facing Android UI refresh is merged into `main` (PR #3).
- Debug Android build validation passed before release.
- Production v0.2.7 / versionCode 27 was built and published successfully in workflow run 49035080288.
- The original production signing certificate was verified: 03422e905b1781c534301a4bdb20983ce8641fa8f0b6502684cebfc4d4cc7570.
- Production R2 object: signal-dpc-v0.2.7.apk (6,035,186 bytes).
- Production API latest metadata now reports v0.2.7 / code 27 and its SHA-256 matches the downloaded APK. The DPC_APK_KEY binding and enrollment QR APK selection now point to v0.2.7.
- API source change is recorded in PR #4, merged to feature/additive-admin-approvals-commissions (merge commit 9396d4b906adfdea809024f5847b5d0458c88469).

## Active work: customer-facing Android app only

The approved customer kiosk visual direction is a polished Signal red-and-black interface with light and dark themes, the existing customer-care hero image, subtle app icons, connectivity shortcuts, and a compact server-authoritative PAID/LOCKED indicator. Keep payment flow behavior and all existing protected app functionality intact.
The current task is a visual redesign of the customer-facing Android DPC app. It must be modern, image-led, polished, and vertically scrollable. This does not authorize redesigning the admin dashboard, super-admin portal, or retailer portal.

Keep the existing behavior and IDs/integrations:
- Device lock/unlock state and lock-task enforcement.
- Device-owner status and policy restrictions.
- Device heartbeat, device-scoped authentication, enrollment QR extras, and FCM registration.
- Server-controlled app allowlist display.
- Secure payment-session creation and payment WebView restricted to the production API host.
- Customer support dial action.
- Existing DPC services, receivers, boot handling, and update checks.

Design direction:
- Premium Signal navy/blue palette with clean light surfaces, rounded cards, strong typography, spacing, and visual illustrations.
- Scrollable home screen with a strong hero, device status, visual service highlights, app access, and clear payment/support actions.
- Use bundled local Android drawable assets; do not rely on external image hosts for essential UI.
- Keep content truthful and data-driven; do not invent balances, installment amounts, or device status.

## Release requirements
- Next Android version must be higher than v0.2.6 / versionCode 26.
- Reuse the original production keystore and verify the certificate fingerprint before publication.
- Build and test before publishing.
- Publish the APK to R2, then verify its checksum, signature, public download, and latest-version metadata.
- Update the production API's latest APK key/version and enrollment QR APK reference to the new release only after the new APK is verified.
- Never label a build successful until production download and signature verification pass.

## Remaining work
1. Install/update v0.2.7 over v0.2.6 on a real Android device and confirm the package signature permits the update.
2. Verify first launch, enrollment QR flow, device-owner state, heartbeat, app allowlist, payment session, support action, lock state, and vertical scrolling on real devices.
3. Exercise enrollment QR generation with an authorized admin session and confirm its checksum matches the published v0.2.7 APK.
4. Record any device-specific issues and fix them additively.
5. Separately, the wider Signal/UpTo DPC system still requires its existing finance workflows, ROHOPay production integration, payment/installment reconciliation, admin-controlled plans, commissions, organization roles, and accurate ID/IMEI scanning. These are not part of this Android UI-only change and must not be removed or silently treated as complete.

## Change discipline
- Additive changes only. Do not restore old commits, replace working portals, remove existing forms, or rewrite unrelated API/payment/authentication flows.
- Do not change the production signing key.
- Do not use sandbox payment settings for production testing.
