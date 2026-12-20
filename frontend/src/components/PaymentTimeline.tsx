import { useQuery } from "@tanstack/react-query";
import { api } from "../api/client";
import type { Lang } from "../utils/i18n";

type Event = { state: string; reason: string; createdAt: string };
const words: Record<Lang, Record<string, string>> = {
  en: { CREATED: "Payment created", PROCESSING: "Processing", UNKNOWN: "Outcome unconfirmed", AUTHORIZED: "Authorized", CAPTURE_PENDING: "Capture awaiting confirmation", CAPTURED: "Payment captured", FAILED: "Payment failed" },
  hi: { CREATED: "भुगतान बनाया गया", PROCESSING: "प्रक्रिया जारी है", UNKNOWN: "नतीजे की पुष्टि बाकी है", AUTHORIZED: "अनुमोदित", CAPTURE_PENDING: "पुष्टि बाकी है", CAPTURED: "भुगतान दर्ज हो गया", FAILED: "भुगतान विफल" },
  kn: { CREATED: "ಪಾವತಿ ರಚಿಸಲಾಗಿದೆ", PROCESSING: "ಪ್ರಕ್ರಿಯೆ ನಡೆಯುತ್ತಿದೆ", UNKNOWN: "ಫಲಿತಾಂಶ ಇನ್ನೂ ದೃಢಪಟ್ಟಿಲ್ಲ", AUTHORIZED: "ಅನುಮೋದಿಸಲಾಗಿದೆ", CAPTURE_PENDING: "ದೃಢೀಕರಣ ಬಾಕಿಯಿದೆ", CAPTURED: "ಪಾವತಿ ದಾಖಲಾಗಿದೆ", FAILED: "ಪಾವತಿ ವಿಫಲವಾಗಿದೆ" },
};
export function PaymentTimeline({ id, token, language }: { id: string; token: string; language: Lang }) {
  const query = useQuery({
    queryKey: ["payment-timeline", id, token],
    queryFn: () => api<Event[]>(`/checkout/payments/${id}/timeline`, {}, token),
    retry: false,
    refetchInterval: 10000,
  });
  return <details className="payment-timeline">
    <summary>{language === "hi" ? "भुगतान का इतिहास" : language === "kn" ? "ಪಾವತಿ ಇತಿಹಾಸ" : "Payment timeline"}</summary>
    {query.isPending ? <p>Loading recorded events…</p> : query.isError ? <p>Timeline unavailable. Please recheck.</p> :
      <ol>{query.data.map((e, i) => <li key={i}>
        <strong>{words[language][e.state] ?? e.state}</strong>
        <small>{new Date(e.createdAt).toLocaleString("en-IN")}</small>
        {language === "en" && <span>{e.reason}</span>}
      </li>)}</ol>}
  </details>;
}
