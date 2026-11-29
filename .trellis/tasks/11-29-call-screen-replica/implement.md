# Implementation

1. Generate and inspect icon sheet, extract assets.
2. Add shared call layout and input RMS, replace previous controls.
3. Test RMS silence/valid sample/clamping, assembleDebug, testDebugUnitTest, lintDebug.
4. Install debug APK on RMX5010 and launch; user explicitly owns device acceptance. Do not operate the call UI for testing.
5. For subtitle revision, verify companion-only fallback, conversation order/roles and draft handoff with unit tests; rerun assembleDebug, testDebugUnitTest and lintDebug, install final APK, then report actual receipts and remaining user acceptance.
