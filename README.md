# AI Hub — Gmail Triage Module

Standalone Android companion app that plugs into [`shawnbasey/ai-hub`](https://github.com/shawnbasey/ai-hub) over Android Binder IPC (`:aihost-contract`, `PROTOCOL_VERSION = 1`).

## Why a Separate Repo?

- **Permission isolation:** Gmail OAuth and `INTERNET` permissions stay strictly inside this app; `ai-hub` never requests Gmail permissions or handles your email credentials.
- **Zero duplicate AI runtime:** `ai-hub` runs on-device Gemma 4 once, drafts strict JSON against this app's declared schemas, and only sends confirmed payloads across `IAiHostConnector`.
- **No cloud hosting or billing required:** Runs directly on your Android phone and talks directly to the free Gmail REST API (`gmail.googleapis.com`).

## Declared Schemas (`appId = "gmail_triage"`)

1. **`triage_rule`** — Reusable sender/domain cleanup rule (`senderPattern`, `category`, `action`, `targetLabel?`, `note?`). Sender patterns are tagged `pseudonymize` and notes `redact_text` so PII is stripped if you ever use AI Hub's Gemini cross-app analysis handoff.
2. **`triage_action`** — Confirmed batch cleanup (`matchQuery`, `action`: `archive | move_to_label | mark_read | trash`, `targetLabel?`, `maxMessages`, `executedDate`, `reason?`).

## Local Setup

1. Clone this repo as a sibling to `ai-hub` so Gradle resolves `:aihost-contract`:
   ```bash
   git clone https://github.com/shawnbasey/ai-hub.git
   git clone https://github.com/shawnbasey/ai-hub-gmail-triage.git
   ```
2. Set your signed AI Host APK certificate SHA-256 in `gradle.properties` or via `-PAI_HOST_CERT_SHA256=<hex>` so `BaseAiHostConnectorService` trusts your `ai-hub` install.
3. Open `ai-hub-gmail-triage` in Android Studio and install on your Android device alongside `ai-hub`. `CompanionAppDiscovery` in `ai-hub` will automatically discover `GmailTriageConnectorService` via `com.aihost.action.CONNECT_APP`.
4. **Enable free Android Gmail OAuth (zero secrets in GitHub):**
   - In Google Cloud Console (no billing account required), enable the **Gmail API** and create an **OAuth Client ID** of type **Android**:
     - Package name: `com.local.gmailtriage`
     - SHA-1 certificate fingerprint: your local debug/release keystore SHA-1 (`./gradlew signingReport`)
   - Add your Gmail address under **OAuth consent screen -> Audience -> Test users** while the app is in Testing mode.
   - No client secret or `google-services.json` is needed; `GmailPlayAuthManager` uses Google Play Services `AuthorizationClient` with the narrow `gmail.modify` scope and keeps tokens strictly in RAM via `GmailAuthSession`.
