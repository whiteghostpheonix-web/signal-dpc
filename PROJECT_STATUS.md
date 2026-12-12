# Signal Electronics DPC — project status

Last updated: 2026-12-13

## Current production baseline
- Android package: `ug.co.signalelectronics.devicefinance`
- Installed production release: v0.2.6 (versionCode 26)
- Production signing identity must remain unchanged:
  `03422e905b1781c534301a4bdb20983ce8641fa8f0b6502684cebfc4d4cc7570`
- APK delivery: Cloudflare R2 bucket `signal-dpc-apk`, served by the production Device Finance API.
- Android release workflow: `.github/workflows/android-apk.yml`
- GitHub repository: `whiteghostpheonix-web/signal-dpc`

## Current implementation status
- Customer-facing Android UI refresh is merged into `main` (PR #3).
- Debug Android build validation passed on the updated source; this is a compile validation only, not a production-signed release.
- App version is now 0.2.7 / versionCode 27.
- No v0.2.7 production APK has been published yet.
- Production API currently still advertises / defaults to v0.2.6 for latest-version metadata and enrollment QR APK selection. Coordinate that update against the current active API source before triggering the production release.

## Active work: customer-facing Android app only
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
1. Finish and review the modern customer-app UI and bundled illustration assets.
2. Build the next signed release using the original keystore.
3. Update only the production API's APK version metadata / QR APK pointer to the verified new artifact; preserve all other API behavior.
4. Verify install-over-update from v0.2.6 on a real Android device.
5. Verify first launch, enrollment, device-owner state, heartbeat, app allowlist, payment session, support action, lock state, and screen scrolling on real devices.
6. Record any device-specific issues and fix them additively.
7. Separately, the wider Signal/UpTo DPC system still requires its existing finance workflows, ROHOPay production integration, payment/installment reconciliation, admin-controlled plans, commissions, organization roles, and accurate ID/IMEI scanning. These are not part of this Android UI-only change and must not be removed or silently treated as complete.

## Change discipline
- Additive changes only. Do not restore old commits, replace working portals, remove existing forms, or rewrite unrelated API/payment/authentication flows.
- Do not change the production signing key.
- Do not use sandbox payment settings for production testing.
