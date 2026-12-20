import { useCallback, useEffect, useState } from "react";
import { Wifi, WifiOff, RefreshCw } from "lucide-react";
import type { Lang } from "../utils/i18n";

type Health = "checking" | "ready" | "slow" | "offline" | "unreachable";
const labels: Record<Lang, Record<Health, string>> = {
  en: {
    checking: "Checking connection to the payment service…",
    ready: "Connection to this payment service looks responsive.",
    slow: "Your connection is responding slowly. Confirmation may take longer.",
    offline: "You appear offline. Reconnect before starting a payment.",
    unreachable: "The payment service could not be reached. Recheck before paying.",
  },
  hi: {
    checking: "भुगतान सेवा से कनेक्शन जाँचा जा रहा है…",
    ready: "भुगतान सेवा से कनेक्शन ठीक लग रहा है।",
    slow: "कनेक्शन धीमा है। पुष्टि में अधिक समय लग सकता है।",
    offline: "आप ऑफ़लाइन हैं। भुगतान शुरू करने से पहले इंटरनेट जोड़ें।",
    unreachable: "भुगतान सेवा तक पहुँच नहीं मिली। फिर जाँचें।",
  },
  kn: {
    checking: "ಪಾವತಿ ಸೇವೆಯ ಸಂಪರ್ಕ ಪರಿಶೀಲಿಸಲಾಗುತ್ತಿದೆ…",
    ready: "ಪಾವತಿ ಸೇವೆಯ ಸಂಪರ್ಕ ಸರಿಯಾಗಿ ಪ್ರತಿಕ್ರಿಯಿಸುತ್ತಿದೆ.",
    slow: "ಸಂಪರ್ಕ ನಿಧಾನವಾಗಿದೆ. ದೃಢೀಕರಣಕ್ಕೆ ಹೆಚ್ಚು ಸಮಯ ಬೇಕಾಗಬಹುದು.",
    offline: "ನೀವು ಆಫ್‌ಲೈನ್‌ನಲ್ಲಿದ್ದೀರಿ. ಪಾವತಿಗೆ ಮೊದಲು ಸಂಪರ್ಕಿಸಿ.",
    unreachable: "ಪಾವತಿ ಸೇವೆಯನ್ನು ತಲುಪಲಾಗಲಿಲ್ಲ. ಮತ್ತೆ ಪರಿಶೀಲಿಸಿ.",
  },
};

// Measures this app's endpoint only. A successful probe cannot verify a bank or guarantee payment.
export function ConnectionCheck({ language, onOffline }: { language: Lang; onOffline: (offline: boolean) => void }) {
  const [health, setHealth] = useState<Health>("checking");
  const check = useCallback(async (signal?: AbortSignal) => {
    if (!navigator.onLine) { setHealth("offline"); onOffline(true); return; }
    setHealth("checking"); onOffline(true);
    const timings: number[] = [];
    for (let i = 0; i < 2; i++) {
      const controller = new AbortController();
      const abort = () => controller.abort();
      signal?.addEventListener("abort", abort, { once: true });
      if (signal?.aborted) controller.abort();
      const timer = window.setTimeout(abort, 3500);
      const start = performance.now();
      try {
        const response = await fetch("/actuator/health/readiness", { cache: "no-store", signal: controller.signal });
        if (!response.ok) throw new Error("Service unavailable");
        timings.push(performance.now() - start);
      } catch {
        if (!signal?.aborted) {
          setHealth(navigator.onLine ? "unreachable" : "offline");
          onOffline(true);
        }
        return;
      } finally {
        window.clearTimeout(timer);
        signal?.removeEventListener("abort", abort);
      }
    }
    if (!signal?.aborted) {
      setHealth(timings.some(t => t > 1200) ? "slow" : "ready");
      onOffline(false);
    }
  }, [onOffline]);
  useEffect(() => {
    const controller = new AbortController();
    const refresh = () => void check(controller.signal);
    refresh();
    window.addEventListener("online", refresh);
    window.addEventListener("offline", refresh);
    return () => {
      controller.abort();
      window.removeEventListener("online", refresh);
      window.removeEventListener("offline", refresh);
    };
  }, [check]);
  const Icon = health === "offline" || health === "unreachable" ? WifiOff : Wifi;
  return <div className={`connection-check ${health}`} role="status">
    <Icon size={19} /><div><strong>Connection check</strong><p>{labels[language][health]}</p></div>
    <button type="button" disabled={health === "checking"} onClick={() => void check()} aria-label="Recheck connection"><RefreshCw size={16} /></button>
  </div>;
}
