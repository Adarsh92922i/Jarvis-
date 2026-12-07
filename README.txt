JARVIS 2.0 — BUILD THE APK

This project now uses the Google Gemini Developer API (gemini-2.5-flash), has a basic chat/typing screen, and reuses the Android SpeechRecognizer instance instead of destroying and recreating it after every recognition result.

BUILD WITH GITHUB ACTIONS
1. Upload ALL files and folders from this project to your GitHub repository, including the hidden .github folder.
2. Open the repository > Actions > Build APK.
3. Wait for the workflow to finish successfully.
4. Open the run > Artifacts > Jarvis-APK, download it, unzip it, and install app-debug.apk.

BUILD WITH ANDROID STUDIO
1. Open this folder in Android Studio.
2. Let Gradle sync finish.
3. Choose Build > Build Bundle(s) / APK(s) > Build APK(s).
4. APK output: app/build/outputs/apk/debug/app-debug.apk.

FIRST-TIME SETUP
1. Create a Gemini API key in Google AI Studio: https://aistudio.google.com/apikey
2. Open JARVIS and paste the Gemini API key, then tap Save Gemini API key.
3. Grant microphone permission.
4. Allow Display over other apps.
5. Enable JARVIS under Android Accessibility settings if you want scrolling, Back, Home, or Recents actions.
6. Tap Start JARVIS while the app is visible. Keep the persistent notification enabled while wake-word listening is active.
7. Say “Hey JARVIS” followed by a supported command, or type in the chat box.

SUPPORTED ACTIONS IN THIS BUILD
- Open an installed app by name
- Web search or open an http/https URL
- Start a phone call / open the dialer (permission and confirmation depend on Android settings)
- Open the camera app (the user taps the shutter)
- Scroll, Back, Home, and Recents using the enabled Accessibility service
- General text questions and conversation

IMPORTANT VOICE LIMITATIONS
Android's built-in SpeechRecognizer is not designed for always-on continuous recognition. This build reuses one recognizer and waits for each result/error before restarting it, which avoids the old destroy/recreate loop. It may still produce system listening tones, network delays, or recognition gaps depending on the phone's speech service. It is a prototype wake-word loop, not a dedicated offline wake-word engine. For a robust, low-latency “Hey JARVIS” detector, integrate a dedicated on-device wake-word engine and its licensed model/key.

PRIVACY AND SECURITY
- The microphone remains active while the foreground listening service is running. Android displays an ongoing notification and microphone indicator. Stop JARVIS from the app when you do not want it listening.
- The Gemini API key is stored in this app's private SharedPreferences. This is convenient for a personal prototype but is not encrypted against a compromised/rooted device. Do not share your APK with a key already saved in it, and do not commit API keys to GitHub.
- Voice recognition may use the phone's configured speech-recognition provider. Gemini receives the recognized text, not continuous raw microphone audio, in this version.
- This is a debug APK workflow intended for personal testing, not a production security design.
