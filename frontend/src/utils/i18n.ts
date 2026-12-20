export type Lang = "en" | "hi" | "kn";

export const LANG_OPTIONS: { code: Lang; label: string; bcp47: string }[] = [
  { code: "en", label: "English", bcp47: "en-IN" },
  { code: "hi", label: "हिन्दी", bcp47: "hi-IN" },
  { code: "kn", label: "ಕನ್ನಡ", bcp47: "kn-IN" },
];

export const CHECKOUT_COPY: Record<
  Lang,
  {
    paying: string;
    capturedTitle: string;
    capturedBody: string;
    pendingTitle: string;
    pendingBody: string;
    recheckBtn: string;
    recheckingBtn: string;
    failedBanner: string;
    chooseMethod: string;
    guardianNote: string;
    disclaimer: string;
    listen: string;
    stopAudio: string;
    audioUnavailable: string;
    adviceHeading: (rec: string, method: string, other: string) => string;
    askHeading: string;
    askPlaceholder: string;
    askBtn: string;
    askHint: string;
  }
> = {
  en: {
    paying: "PAYING",
    capturedTitle: "Simulated payment captured",
    capturedBody: "The simulated provider recorded the customer debit.",
    pendingTitle: "Awaiting definitive confirmation",
    pendingBody:
      "A timeout does not mean failure. This order blocks another debit while its original outcome is unresolved.",
    recheckBtn: "Recheck original provider",
    recheckingBtn: "Checking original provider…",
    failedBanner:
      "The provider definitively declined this attempt. You may select another synthetic instrument and try again.",
    chooseMethod: "Choose a simulated method",
    guardianNote:
      "Paytm UPI Circle hook (simulated): would alert the primary family member about this unresolved payment before any retry.",
    disclaimer:
      "Simulation only. No real money is moved. Do not enter card numbers, CVVs, UPI PINs or banking credentials.",
    listen: "Listen",
    stopAudio: "Stop audio",
    audioUnavailable: "Voice playback is unavailable in this browser.",
    adviceHeading: (rec, method, other) =>
      rec === "STOP"
        ? "Pause here"
        : rec === "SWITCH"
          ? "Try " + other
          : "Wait before retrying " + method,
    askHeading: "Ask about this payment",
    askPlaceholder: "Why was card recommended?",
    askBtn: "Ask AI",
    askHint:
      "Get an explanation of this payment and its recovery advice. Do not enter card or bank details.",
  },
  hi: {
    paying: "भुगतान प्राप्तकर्ता",
    capturedTitle: "डेमो भुगतान सफल हो गया",
    capturedBody: "सिमुलेशन प्रदाता ने भुगतान दर्ज कर लिया है।",
    pendingTitle: "पुष्टि का इंतज़ार है — दोबारा न भेजें",
    pendingBody:
      "टाइमआउट का मतलब फेल होना नहीं है। जब तक बैंक/प्रदाता से पक्का जवाब न मिले, दोबारा पैसे कटने से रोका गया है।",
    recheckBtn: "पुराने प्रदाता से स्थिति जाँचें",
    recheckingBtn: "जाँच हो रही है…",
    failedBanner:
      "इस कोशिश को प्रदाता ने साफ तौर पर मना कर दिया है। आप दूसरा तरीका चुनकर फिर से कोशिश कर सकते हैं।",
    chooseMethod: "भुगतान का तरीका चुनें (सिमुलेशन)",
    guardianNote:
      "Paytm UPI Circle हुक (सिमुलेशन): दोबारा कोशिश से पहले परिवार के मुख्य सदस्य को अलर्ट भेजा जाता।",
    disclaimer:
      "यह केवल सिमुलेशन है। कोई असली पैसा नहीं कटता। कार्ड नंबर, CVV, UPI PIN या बैंक पासवर्ड न डालें।",
    listen: "सुनें",
    stopAudio: "रोकें",
    audioUnavailable: "इस ब्राउज़र में वॉइस प्लेबैक उपलब्ध नहीं है।",
    adviceHeading: (rec, method, other) =>
      rec === "STOP"
        ? "अभी यहाँ रुकें"
        : rec === "SWITCH"
          ? other + " से कोशिश करें"
          : method + " दोबारा करने से पहले रुकें",
    askHeading: "इस भुगतान के बारे में पूछें",
    askPlaceholder: "कार्ड क्यों सुझाया गया? क्या पैसे कटे?",
    askBtn: "AI से पूछें",
    askHint:
      "अपने भुगतान की सरल हिंदी में जानकारी पाएँ। कार्ड या बैंक विवरण न लिखें।",
  },
  kn: {
    paying: "ಪಾವತಿಸುತ್ತಿರುವುದು",
    capturedTitle: "ಡೆಮೊ ಪಾವತಿ ಯಶಸ್ವಿಯಾಗಿದೆ",
    capturedBody: "ಸಿಮ್ಯುಲೇಶನ್ ಪೂರೈಕೆದಾರರು ಪಾವತಿಯನ್ನು ದಾಖಲಿಸಿದ್ದಾರೆ.",
    pendingTitle: "ದೃಢೀಕರಣಕ್ಕಾಗಿ ಕಾಯುತ್ತಿದೆ — ಮತ್ತೆ ಕಳುಹಿಸಬೇಡಿ",
    pendingBody:
      "ಟೈಮ್‌ಔಟ್ ಎಂದರೆ ವಿಫಲವಾಯಿತು ಎಂದರ್ಥವಲ್ಲ. ಮೂಲ ಪೂರೈಕೆದಾರರಿಂದ ದೃಢೀಕರಣ ಸಿಗುವವರೆಗೆ ಮತ್ತೊಮ್ಮೆ ಹಣ ಕಡಿತವಾಗುವುದನ್ನು ತಡೆಯಲಾಗಿದೆ.",
    recheckBtn: "ಮೂಲ ಪೂರೈಕೆದಾರರಿಂದ ಸ್ಥಿತಿ ಪರಿಶೀಲಿಸಿ",
    recheckingBtn: "ಪರಿಶೀಲಿಸುತ್ತಿದೆ…",
    failedBanner:
      "ಈ ಪ್ರಯತ್ನವನ್ನು ಪೂರೈಕೆದಾರರು ಸ್ಪಷ್ಟವಾಗಿ ತಿರಸ್ಕರಿಸಿದ್ದಾರೆ. ನೀವು ಬೇರೆ ವಿಧಾನವನ್ನು ಆರಿಸಿ ಮತ್ತೆ ಪ್ರಯತ್ನಿಸಬಹುದು.",
    chooseMethod: "ಪಾವತಿ ವಿಧಾನ ಆರಿಸಿ (ಸಿಮ್ಯುಲೇಶನ್)",
    guardianNote:
      "Paytm UPI Circle ಹುಕ್ (ಸಿಮ್ಯುಲೇಶನ್): ಮತ್ತೆ ಪ್ರಯತ್ನಿಸುವ ಮೊದಲು ಕುಟುಂಬದ ಮುಖ್ಯ ಸದಸ್ಯರಿಗೆ ಎಚ್ಚರಿಕೆ ಕಳುಹಿಸಲಾಗುತ್ತದೆ.",
    disclaimer:
      "ಇದು ಸಿಮ್ಯುಲೇಶನ್ ಮಾತ್ರ. ನಿಜವಾದ ಹಣ ವರ್ಗಾವಣೆಯಾಗುವುದಿಲ್ಲ. ಕಾರ್ಡ್ ಸಂಖ್ಯೆ, CVV, UPI PIN ಅಥವಾ ಬ್ಯಾಂಕ್ ವಿವರಗಳನ್ನು ನಮೂದಿಸಬೇಡಿ.",
    listen: "ಕೇಳಿ",
    stopAudio: "ನಿಲ್ಲಿಸಿ",
    audioUnavailable: "ಈ ಬ್ರೌಸರ್‌ನಲ್ಲಿ ಧ್ವನಿ ಪ್ಲೇಬ್ಯಾಕ್ ಲಭ್ಯವಿಲ್ಲ.",
    adviceHeading: (rec, method, other) =>
      rec === "STOP"
        ? "ಇಲ್ಲಿ ನಿಲ್ಲಿರಿ"
        : rec === "SWITCH"
          ? other + " ಪ್ರಯತ್ನಿಸಿ"
          : method + " ಮರುಪ್ರಯತ್ನಿಸುವ ಮೊದಲು ಕಾಯಿರಿ",
    askHeading: "ಈ ಪಾವತಿಯ ಬಗ್ಗೆ ಕೇಳಿ",
    askPlaceholder: "ಕಾರ್ಡ್ ಏಕೆ ಸೂಚಿಸಲಾಗಿದೆ? ಹಣ ಕಡಿತವಾಗಿದೆಯೇ?",
    askBtn: "AI ಕೇಳಿ",
    askHint:
      "ನಿಮ್ಮ ಪಾವತಿಯ ಬಗ್ಗೆ ಸರಳ ಕನ್ನಡದಲ್ಲಿ ಮಾಹಿತಿ ಪಡೆಯಿರಿ. ಕಾರ್ಡ್ ಅಥವಾ ಬ್ಯಾಂಕ್ ವಿವರಗಳನ್ನು ಬರೆಯಬೇಡಿ.",
  },
};

export function speakText(
  text: string,
  lang: Lang,
  onEnd: () => void,
): boolean {
  if (typeof window === "undefined" || !("speechSynthesis" in window))
    return false;
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    const meta = LANG_OPTIONS.find((l) => l.code === lang) ?? LANG_OPTIONS[0];
    utter.lang = meta.bcp47;
    const voices = window.speechSynthesis.getVoices();
    const match =
      voices.find((v) => v.lang.toLowerCase() === meta.bcp47.toLowerCase()) ??
      voices.find((v) => v.lang.toLowerCase().startsWith(lang));
    if (match) utter.voice = match;
    utter.onend = onEnd;
    utter.onerror = onEnd;
    window.speechSynthesis.speak(utter);
    return true;
  } catch {
    return false;
  }
}

export function stopSpeech(): void {
  if (typeof window !== "undefined" && "speechSynthesis" in window) {
    window.speechSynthesis.cancel();
  }
}
