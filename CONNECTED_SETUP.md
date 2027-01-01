# Connected Services Setup Guide

Money Map works **100% offline by default**. The integrations below are completely optional and use **your own free accounts and keys** — there is no Money Map backend server. All API keys and OAuth tokens are encrypted on your phone with **Android Keystore (AES-256-GCM)**.

---

## 1. Google Drive & Gmail (One Shared OAuth Client)

One Google OAuth Client ID connects **both** Google Drive backups (`drive.file`) and read-only Gmail transaction sync (`gmail.readonly`).

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a new project (e.g., `MoneyMap`).
2. **Enable both APIs** under **APIs & Services → Library**:
   - **Google Drive API**
   - **Gmail API**
3. **Configure the OAuth consent screen** (**Google Auth Platform → Branding / Audience / Data Access**):
   - User Type: **External**
   - Add **App name** (`MoneyMap`), support email, and developer contact email.
   - Under **Data Access → Scopes**, add:
     - `https://www.googleapis.com/auth/drive.file` *(only backup files created by Money Map)*
     - `https://www.googleapis.com/auth/gmail.readonly` *(read-only email access for bank alerts)*
   - Under **Audience → Test users**, add **every Google account** you will sign in with.
4. **Create the OAuth Client ID** (**APIs & Services → Credentials → Create Credentials → OAuth client ID**):
   - Application type: **Android**
   - Name: `MoneyMap`
   - Package name: `com.moneymap.app` *(use `com.moneymap.app.debug` for debug builds)*
   - SHA-1 certificate fingerprint: run `keytool -list -v -keystore <your-keystore>` (for the official v1.1.0/v1.2.0 builds: `A1:77:BB:00:97:A0:A1:E3:0B:38:2B:D7:0C:26:59:C0:85:36:59:6C`)
   - Under **Advanced settings**, turn ON **Enable custom URI scheme** → **Save**.
5. Copy the **Client ID** (`...apps.googleusercontent.com`) — no Client Secret is needed (PKCE is used).
6. In **Money Map**:
   - **Google Drive:** Settings › **Connected** › **Google Drive & OneDrive** → paste Client ID → **Connect**.
   - **Gmail:** Settings › **Connected** › **Email Transactions** (or **+ › From Email**) → tap **Connect Gmail**.
   - Google redirects back via `com.moneymap.app:/oauth2redirect`.
   - On the *"Google hasn't verified this app"* screen (normal for personal Testing-mode apps), tap **Continue**.

---

## 2. OneDrive Cloud Backup (Free)

1. Open [Microsoft Entra admin center](https://entra.microsoft.com) → **Identity → Applications → App registrations → New registration**.
2. Fill in:
   - **Name:** `MoneyMap`
   - **Supported account types:** *Accounts in any organizational directory and personal Microsoft accounts*
   - **Redirect URI:** Platform **Mobile and desktop applications**, URI:
     ```
     moneymap://oauth2redirect
     ```
3. Click **Register** and copy the **Application (client) ID** from **Overview**.
4. Under **Authentication → Advanced settings**, set **Allow public client flows** to **Yes** → **Save**.
5. Under **API permissions → Add a permission → Microsoft Graph → Delegated permissions**, add:
   - `Files.ReadWrite`
   - `offline_access`
6. In **Money Map**: Settings › **Connected** › **Google Drive & OneDrive** → paste the Client ID → **Connect**.
   - Backups are stored in a visible **`MoneyMap Backups`** folder in OneDrive.

---

## 3. Zoho Mail Transactions (Free)

1. Open the [Zoho API Console](https://api-console.zoho.in) matching your account region (`.in`, `.com`, `.eu`, `.com.au`, or `.jp`).
2. Click **Add Client** → **Server-based Applications** (or **Mobile-based Applications**).
3. Fill in:
   - **Client Name:** `MoneyMap`
   - **Homepage URL:** `https://github.com/arjun-varma-vegesna/MoneyMap`
   - **Authorized Redirect URIs:**
     ```
     moneymap://oauth2redirect
     ```
4. Click **Create** and copy the **Client ID**.
5. In **Money Map**: Settings › **Connected** › **Email Transactions** (or **+ › From Email**):
   - Select your matching **Zoho Region** (e.g., `India (.in)`).
   - Paste the **Zoho OAuth Client ID** → tap **Connect Zoho Mail**.
   - Approves read-only scopes: `ZohoMail.messages.READ,ZohoMail.accounts.READ`.

---

## 4. AI Financial Advisor (Free API Tiers)

Open **AI Advisor** (from the Home **AI Tips** card or **Settings › Connected › AI Financial Advisor**), tap the settings icon, pick a provider, and paste your free API key:

### Option A: Groq (Free & Ultra-Fast)
1. Go to [console.groq.com](https://console.groq.com) and sign in.
2. Open **API Keys** → **Create API Key** → copy the key (`gsk_...`).
3. In Money Map, select **Groq (Free & Fast)**, choose a free model (e.g., `openai/gpt-oss-120b`, `openai/gpt-oss-20b`, or `qwen/qwen3-32b`), paste your key, and tap **Save**.

### Option B: Google Gemini (Free Tier)
1. Go to [aistudio.google.com](https://aistudio.google.com) → **Get API key** → **Create API key**.
2. In Money Map, select **Google Gemini (Free)**, choose `gemini-2.5-flash` (default) or `gemini-2.5-flash-lite`, paste your key, and tap **Save**.
   > *Privacy note:* Outside the EEA/UK/Switzerland, Google's free-tier Gemini prompts may be used to improve models.

### Option C: OpenRouter (Free `:free` Models)
1. Go to [openrouter.ai/keys](https://openrouter.ai/keys) → **Create Key**.
2. In Money Map, select **OpenRouter (Free Router)** (`openrouter/free` automatically routes to an available `:free` model), paste your key, and tap **Save**.

### Option D: Custom (OpenAI-Compatible)
- Works with local **Ollama**, **LM Studio**, or any HTTPS OpenAI-compatible `/chat/completions` endpoint. Plaintext `http://` is only allowed for `localhost` / `127.0.0.1` / LAN addresses.
