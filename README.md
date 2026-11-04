<div align="center">

# ⚡ VT-Neo
### Your AI Coding Agents & Cloud Servers — Right in Your Pocket

**Run Claude Code, OpenCode, Codex, Cursor Agent, and Aider on your remote servers from your Android phone or tablet.**  
*Get a phone notification when your AI finishes a feature or asks for permission, tap **Approve** or **Reply** from your lock screen, and preview your live web app without touching a laptop.*

[![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20Foldables%20%7C%20Tablets-3DDC84?logo=android&logoColor=white)](#)
[![AI Ready](https://img.shields.io/badge/Built%20For-Vibe%20Coders%20%26%20Builders-8B5CF6)](#)
[![Security](https://img.shields.io/badge/Security-Android%20Keystore%20Vault-10B981)](#)
[![Technical Docs](https://img.shields.io/badge/Deep%20Dive-Technical%20Terminal%20Spec-0EA5E9)](docs/terminal.md)

</div>

## Cloning with binary artifacts

Install [Git LFS](https://git-lfs.com/) before cloning, then run:

```sh
git lfs install
git clone https://github.com/SuperPauly/PKTerm.git
cd PKTerm
```

Git LFS downloads `lib/speech-debug.aar` and `app/build/outputs/apk/debug/app-debug.apk` automatically during checkout. These artifacts are available on `feat/offline-speech-terminal` until its pull request is merged; use `git clone --branch feat/offline-speech-terminal https://github.com/SuperPauly/PKTerm.git` to fetch them before then.

For an existing clone, install Git LFS, check out the branch containing the artifacts, and run `git lfs pull`. Without Git LFS installed, or with `GIT_LFS_SKIP_SMUDGE=1`, checkout leaves small pointer files instead of the binaries. GitHub LFS storage and download limits apply.

Other generated build output stays ignored. The APK is a debug build, not a release distribution.

---

## ✨ What is VT-Neo?

Most mobile server apps were designed decades ago for system administrators typing cryptic commands on tiny keyboards.

**VT-Neo is built for modern Vibe Coders, indie hackers, and AI-first builders.** Whether you are away from your desk, on the couch, or commuting, VT-Neo turns your Android phone or foldable into a remote mission control center for your AI coding agents and cloud workspaces.

> [!TIP]
> **Are you a terminal expert or systems engineer?**  
> We kept this README jargon-free! If you want the deep technical breakdown of our 60fps rendering engine, inline graphics/keyboard support, and terminal control codes, check out [**`docs/terminal.md`**](docs/terminal.md).

---

## 🚀 Why Vibe Coders Love VT-Neo

### 1. 🤖 Control Your AI Agents From Anywhere
Running **Claude Code**, **OpenCode**, **Codex**, **Gemini CLI**, or **Aider** on a cloud server or home Mac/Linux box?
* **ADE Orchestrator & Agent Dashboard:** See every AI agent working across all your servers in one visual dashboard—who is actively coding, who is waiting on your answer, and who just finished.
* **One-Tap Approve & Deny:** When an agent asks *"Can I edit `App.tsx` and run tests?"*, you don't have to hunt for tiny keys—just tap the big **Approve**, **Deny**, or **Reply** button.
* **Multi-Line Prompt Composer:** Write long, detailed vibe-coding prompts comfortably in a dedicated composer sheet with saved prompt templates, history, and voice dictation—then send the whole prompt cleanly in one tap.

### 2. 🔔 Phone Notifications That Actually Let You Reply
Don't stare at a loading spinner while your AI refactors your project.
* Put your phone in your pocket and go grab a coffee.
* The moment your AI agent needs permission or finishes its task, **VT-Neo pops up a native Android notification**.
* Tap **Approve**, **Deny**, or type a follow-up prompt **directly inside the notification banner** without even switching tabs.

### 3. 🌐 Preview Your Web App Live on Your Phone
Building a Next.js, Vite, React, Python, or Node app on a remote server?
* Open **Port Forwarding** and tap a 1-click preset (`:3000`, `:5173`, `:8000`, `:8888`).
* VT-Neo tunnels your remote dev server straight to your phone and opens a **built-in Live Web Preview** so you can test your UI changes immediately.

### 4. 🔐 Android Keystore Vault (Zero-Stress SSH Keys)
Passwords are easy to forget, and managing key files by hand is painful.
* **Encrypted Hardware Vault:** Generate a new key or paste an existing key directly into VT-Neo's **Android Keystore Vault**, protected by your phone's hardware encryption.
* **Pick a Key & Connect:** Link any saved key to your servers with a tap, or use **Add to VPS** to automatically install your key onto a new server so you never have to type your password again.
* **Easy Import & Export:** Moving to a new device? Import and export your keys anytime without losing your setup.

### 5. 📶 Built for Real-World Mobile Networks (Auto-Reconnect)
Walking out of your house from Wi-Fi onto 5G? Stepping into an elevator?
* VT-Neo's **Reconnection Manager** watches your mobile signal in real time.
* When your connection briefly drops or switches between Wi-Fi and cellular data, VT-Neo **automatically reconnects your session and puts you right back in the folder you were working in**.

---

## 🛠️ Everything You Need in One App

| Feature | How It Helps You Build Faster |
| :--- | :--- |
| **🎨 320+ Themes & Coding Fonts** | Customize every server tab with over 320 colorful **Rainglow themes** and crisp developer fonts, plus smooth pinch-to-zoom text sizing. |
| **🔍 Git Diff & Code Review** | Tap the **Git Review** button to see every file your AI agent just changed, inspect green/red line diffs, and open files in the built-in code editor. |
| **📁 Visual File Manager (SFTP)** | Browse your server's folders like a normal file app—upload images from your phone, download builds, or edit code files directly. |
| **◫ Split-Screen Multitasking** | View two server tabs side-by-side or stacked on top of each other—keep your AI agent on one side and your dev server logs on the other. |
| **⚡ Custom Macro Buttons** | Pin your favorite commands (`npm run dev`, `git status`, `claude --resume`) to the bottom toolbar as 1-tap color-coded buttons. |
| **🛡️ Secret Redaction** | Sharing terminal output to Discord, Slack, or X? Turn on **Redact Secrets** when copying output so API keys and tokens are automatically masked. |

---

## ⚡ Quick Start in 60 Seconds

1. **Create or Save a Key (Optional):** Open **SSH Keys** from the menu and tap **New Key** (or **Keystore** to save an existing key into the Android Keystore Vault).
2. **Add Your Server:** Open **Saved Sessions**, tap **+**, and enter your server's IP/hostname, username, and choose your Password or saved Keystore Key.
3. **Start Vibe Coding:** Tap your server to connect! Launch your favorite AI coding tool (`claude`, `opencode`, `codex`, `aider`), and open the **ADE Orchestrator** menu anytime to monitor and control your agents visually.

---

## 📚 Deep Technical Documentation

Want to know how VT-Neo achieves 60fps zero-allocation rendering, inline graphics, keyboard disambiguation, shell integration, and agent telemetry under the hood?

👉 **[Read the Technical Terminal & Protocol Specification (`docs/terminal.md`)](docs/terminal.md)**

---

## 🛡️ Code Quality, Architecture Guardrails & Git Workflow

VT-Neo includes an automated Kotlin + Jetpack Compose quality gate, Konsist architectural boundary suite, 7-stage `pre-commit` / Gitleaks security pipeline, and `git ship` workflow:

* **Activate / Repair Local Hooks & Tools:** `python3 scripts/install-quality-tools.py`
* **Fast Pre-Commit Check (~16s):** `./gradlew qualityFast --console=plain`
* **Safe Auto-Formatting (~3s):** `./gradlew qualityFix --console=plain`
* **Full Pre-Push & CI Gate (~45s):** `./gradlew qualityCheck --console=plain`
* **Ship a Feature / `wip-*` Branch & Create PR:** `git ship`

👉 **[Read the Code Quality & Git Workflow Guide (`docs/QUALITY_AND_GIT_WORKFLOW_GUIDE.md`)](docs/QUALITY_AND_GIT_WORKFLOW_GUIDE.md)**  
👉 **[Read the Verification & Benchmark Report (`docs/QUALITY_VERIFICATION.md`)](docs/QUALITY_VERIFICATION.md)**
