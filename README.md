# oxproxion

oxproxion is an Android chat app for language models served on your own network by llama.cpp, or by a server that answers like it.

## Features

- **Chats**: kept automatically, with pin, rename, archive and delete, and bulk delete. Import and export to a file; export before uninstalling, or the chats are lost.
- **Per-chat settings**: system prompt, reasoning, tools, streaming replies, conversation mode and how many past messages are sent. New chats start from configurable defaults.
- **Models**: browse the models your server offers, add them to your list, and see or unload the ones the server has loaded. Models that accept images are marked.
- **Attachments**: text files, and for vision models photos, gallery images and PDF pages.
- **System prompts**: a library you can edit, reorder, import and export. Variables such as `{{oxdate}}` and `{{oxtime}}` are replaced when a message is sent.
- **Tools**: the model can work with files in `Download/oxproxion`, set alarms, timers and calendar events, use location and navigation, open apps, and search the web with Brave or Exa (with your own API key). Each tool can be turned on or off, and calls can require your approval.
- **Messages**: copy as Markdown, read aloud or save as WAV, save as a file, edit, resend or delete. Chats can be copied, saved as HTML or printed.
- **Utility model**: a separate model for chat titles, correcting typed text, and the "Fix with oxproxion" text-selection action in other apps.
- **Android integration**: share text from other apps to start a chat, use the app as the digital assistant, and get a notification when a reply finishes in the background.
- **Network**: optional API key for the server, an optional WireGuard tunnel to reach it, and an optional proxy for the search tools.
- **Privacy**: no trackers, analytics or ads. Messages go only to the server you configure; search queries go to Brave or Exa when those tools are used.

The in-app help (Settings > Help) describes every screen.

## Setup

oxproxion does not run models itself and includes no setup guide for the server. You need:

1. A llama.cpp server (or one that answers like it) reachable from the phone, over your LAN or through the WireGuard tunnel. Use https if chats should not cross the network unencrypted. Chats are stored unencrypted on the device.
2. Its address in **Settings > Network & API > LAN Settings**, plus an API key if the server needs one.
3. A model added from the model list: tap the model name at the top of a chat, open the menu and choose **Browse LAN models**.

## Building

Requirements: Android Studio (or the Android SDK and JDK 17 or later). The app targets Android 12 (API 31) and later.

```bash
git clone https://github.com/shoftee/oxproxion.git
cd oxproxion
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## Built with

Kotlin, coroutines, AndroidX (Fragments, ViewModel, Room) with view binding, Material Components, Ktor with OkHttp, kotlinx.serialization and Markwon.

## License

Apache License 2.0. See [LICENSE](LICENSE). Provided as is, without warranty.

oxproxion was created by [stardomains3](https://github.com/stardomains3/oxproxion). If you find it useful, consider supporting its developer: [Buy Me a Coffee](https://www.buymeacoffee.com/oxproxion).
