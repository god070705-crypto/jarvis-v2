# JARVIS (काला डिज़ाइन) – नया वर्ज़न

## क्या बदला
1. **Settings में सिर्फ 2 बॉक्स**
   - **Model Box**: हर लाइन में एक model।
   - **API Key Box**: हर लाइन में एक key (किसी भी कंपनी की)।
2. **Error 1011 / quota पर अपने-आप अगली Key/Model**: यूज़र को कोई एरर नहीं दिखता, "Connecting..." के बाद ऐप चलता रहता है। एरर तभी दिखेगा जब *सारी* Key/Model खत्म हों।
3. **कुछ काटना नहीं पड़ता**: बॉक्स का टेक्स्ट ज्यों का त्यों सेव रहता है। किसी लाइन को बंद करना हो तो उसके आगे `#` लगा दें (डिलीट नहीं होती)। नई लाइन नीचे जोड़ दें, ऐप दोबारा नहीं बनवाना।
4. **काला डिज़ाइन वही**, ऊपर से पुराने नीले वर्ज़न वाले फीचर वापस:
   - **माइक बटन** (सफ़ेद गोल बटन पर काला आइकन): टैप करने पर mic mute/unmute।
   - **स्पीकर बटन** (काला आइकन) + `Output: Earpiece` लाइन: टैप करने पर Earpiece → Speaker → Headset।
5. बाकी सब पहले जैसा: ring, Volume 200% स्लाइडर, फ्लोटिंग बटन, alarm/timer/reminder/to-do/notes/calculator, Google Search।

## Key / Model कैसे लिखें

**API Key Box** (हर लाइन में एक):
```
AIzaSy...            ← Gemini (AIza.. या AQ.. वाली)
AQ.Ab8...            ← Gemini (दूसरे अकाउंट की)
sk-...               ← OpenAI
gsk_...              ← Groq
sk-or-...            ← OpenRouter
xai-...              ← xAI
sk-ant-...           ← Anthropic
deepseek|sk-...      ← कंपनी का नाम | key
https://host/v1|KEY  ← कोई भी OpenAI-compatible कंपनी
# AIzaOld...         ← # = बंद (डिलीट नहीं)
```

**Model Box** (हर लाइन में एक):
```
gemini-3.1-flash-live-preview
gemini-3.5-flash-lite
gemma-4-26b-a4b-it
gpt-4o-mini
openai:gpt-4o-mini        ← सिर्फ OpenAI key के साथ
groq:llama-3.3-70b-versatile
```
- `gemini…` / `gemma…` वाले model सिर्फ Gemini keys के साथ चलते हैं।
- बाकी नाम हर non-Gemini key के साथ आज़माए जाते हैं; `कंपनी:model` लिखने पर सिर्फ उसी कंपनी की key से।
- क्रम: पहले model की सारी keys, फिर अगला model। जो combination फेल हुआ वह 5 मिनट के लिए छोड़ दिया जाता है।

## ज़रूरी बातें (ईमानदारी से)
- **आवाज़ वाला सीधा (Live) मोड सिर्फ Gemini Live models में है।** `gemma…` जैसे model वॉइस स्ट्रीमिंग सपोर्ट नहीं करते; वे फेल होकर अगले पर चले जाएंगे। अगर सूची में कोई live model नहीं है तो Gemini keys पर भी आवाज़ नहीं चलेगी।
- **दूसरी कंपनियों** (OpenAI, Groq आदि) के लिए ऐप फोन का speech-to-text + text-to-speech इस्तेमाल करता है (Google Speech/TTS इंस्टॉल होना चाहिए)। यह Gemini Live जितना तेज़ और स्वाभाविक नहीं होगा। इसमें Google Search नहीं है; बाकी टूल्स चलते हैं।
- **एक ही Google प्रोजेक्ट की कई keys का quota साझा होता है।** switch का फायदा तभी है जब keys अलग-अलग प्रोजेक्ट/अकाउंट की हों।
- पुराना APK और यह नया APK अलग signing key से बने हों तो अपडेट नहीं होगा: पहले पुराना ऐप uninstall करें और Keys दोबारा डालें।
- मैं यहाँ Android SDK के बिना काम कर रहा था, इसलिए यह प्रोजेक्ट मेरी तरफ से **बिल्ड करके टेस्ट नहीं हुआ**। पहली बार GitHub Actions में कोई compile error आए तो लॉग यहाँ भेज दें, मैं ठीक कर दूँगा।
- पुरानी API key स्क्रीनशॉट में दिख गई थी; उसे AI Studio से हटाकर नई बना लें।

## APK बनाना (फोन से) – GitHub Actions (सबसे आसान)

APK GitHub के सर्वर पर बनता है, फोन पर Android SDK नहीं चाहिए।

### तरीका A: Termux से (सबसे भरोसेमंद)
1. Termux इंस्टॉल करें (F-Droid से)। फिर:
```
pkg update -y && pkg install -y git unzip
termux-setup-storage
```
2. `JARVIS_Project.zip` को फोन के Download में रखकर:
```
cd ~
unzip ~/storage/downloads/JARVIS_Project.zip
cd JARVIS_Project
```
3. github.com पर लॉगिन करके **New repository** बनाएँ (नाम: `jarvis`, खाली, Public या Private)।
4. github.com → Settings → Developer settings → Personal access tokens → **Tokens (classic)** → Generate: ✔ `repo` और ✔ `workflow`। टोकन कॉपी करें।
5. Termux में:
```
git init
git add -A
git commit -m "JARVIS"
git branch -M main
git remote add origin https://github.com/आपका_यूज़रनेम/jarvis.git
git push -u origin main
```
(पासवर्ड की जगह टोकन चिपकाएँ।)
6. GitHub में रिपॉज़िटरी खोलें → **Actions** टैब → "Build JARVIS APK" चलता दिखेगा (3–6 मिनट)।
7. हरा ✔ होने पर उस run को खोलें → नीचे **Artifacts → JARVIS-debug-apk** डाउनलोड करें → ZIP खोलकर `app-debug.apk` इंस्टॉल करें ("Unknown sources" की अनुमति दें)।

अगली बार कोड बदलकर `git add -A && git commit -m x && git push` करें, APK फिर बन जाएगा। हाथ से चलाने के लिए Actions → Build JARVIS APK → **Run workflow**।

### तरीका B: सिर्फ ब्राउज़र (Chrome → Desktop site)
रिपॉज़िटरी में **Add file → Upload files** से फ़ाइलें डाल सकते हैं, लेकिन फोन का ब्राउज़र फ़ोल्डर अपलोड नहीं करता और `.github/workflows/build.yml` जैसे पाथ हाथ से बनाने पड़ते हैं। 25 फ़ाइलों के लिए यह थकाऊ है; तरीका A बेहतर है।

### AIDE / Termux में सीधा बिल्ड?
यह प्रोजेक्ट Gradle 8 + Android Gradle Plugin 8.5 + Kotlin 1.9 मांगता है। AIDE इतने नए टूलचेन को नहीं चलाता, और Termux (ARM) पर आधिकारिक Android SDK/aapt2 चलाना बहुत मुश्किल है। इसलिए GitHub Actions ही सुझाता हूँ।

### कंप्यूटर पर हो तो
Android Studio में फ़ोल्डर खोलें → Build → Build APK(s)। या Gradle 8.7 इंस्टॉल करके `gradle assembleDebug`; APK: `app/build/outputs/apk/debug/app-debug.apk`.

## फ़ाइलों का नक्शा
- `Rotator.kt` – Model Box × Key Box → combinations, 5-मिनट cooldown
- `JarvisSession.kt` – Gemini Live WebSocket, mic/speaker, auto-switch
- `ChatEngine.kt` – दूसरी कंपनियों के लिए (STT → chat API → TTS)
- `MainActivity.kt`, `RingView.kt`, `FloatingButton.kt`, `KeepAliveService.kt`
- `Tools.kt`, `Prompt.kt`, `Ist.kt`, `ReminderReceiver.kt`
- `res/layout/*.xml`, `res/drawable/*.xml` – वही काला डिज़ाइन
