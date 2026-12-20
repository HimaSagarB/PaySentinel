export type Category = "Food" | "Shopping" | "Travel" | "Bills" | "Groceries";
export type Expense = { id: string; label: string; category: Category; amount: number; date: string };
export type Goal = { id: string; name: string; target: number; saved: number };
export type FamilyBill = { id: string; name: string; amount: number; shared: boolean; settled: boolean };
export type MoneyDemo = {
  expenses: Expense[];
  previous: Expense[];
  goals: Goal[];
  family: { enabled: boolean; invited: boolean; accepted: boolean; bills: FamilyBill[] };
  privacy: { insights: boolean; externalAi: boolean };
  budget: number;
  balance: number;
  upcoming: { id: string; name: string; amount: number; date: string }[];
};

export const categories: Category[] = ["Food", "Shopping", "Travel", "Bills", "Groceries"];
const monthDate = (offset: number, day: number) => {
  const now = new Date();
  const d = new Date(now.getFullYear(), now.getMonth() + offset, day);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
};
export function initialMoneyDemo(): MoneyDemo {
  const rows: [string, Category, number][] = [
    ["Lunch & groceries", "Groceries", 2400], ["Food orders", "Food", 3300],
    ["Clothing", "Shopping", 2800], ["Metro & cab", "Travel", 1500],
    ["Electricity & internet", "Bills", 3000],
  ];
  const prior: [string, Category, number][] = [
    ["Groceries", "Groceries", 2400], ["Food orders", "Food", 2200],
    ["Shopping", "Shopping", 1600], ["Travel", "Travel", 1200], ["Bills", "Bills", 3000],
  ];
  return {
    expenses: rows.map(([label, category, amount], i) => ({ id: `current-${i}`, label, category, amount, date: monthDate(0, Math.min(i + 1, new Date().getDate())) })),
    previous: prior.map(([label, category, amount], i) => ({ id: `previous-${i}`, label, category, amount, date: monthDate(-1, i + 1) })),
    goals: [{ id: "laptop", name: "Laptop fund", target: 25000, saved: 7000 }],
    family: { enabled: false, invited: false, accepted: false, bills: [
      { id: "internet", name: "Home internet", amount: 900, shared: false, settled: false },
      { id: "electricity", name: "Electricity", amount: 1200, shared: false, settled: false },
    ] },
    privacy: { insights: true, externalAi: false },
    budget: 10000,
    balance: 8500,
    upcoming: [3, 6].map((days, i) => {
      const date = new Date(); date.setDate(date.getDate() + days);
      return { id: `upcoming-${i}`, name: i ? "Internet bill" : "Electricity bill",
        amount: i ? 900 : 1400, date: date.toLocaleDateString("en-IN", { day: "numeric", month: "short" }) };
    }),
  };
}
export function total(rows: Expense[]) { return rows.reduce((sum, r) => sum + r.amount, 0); }
export function breakdown(rows: Expense[]) {
  return categories.map(category => ({ category, amount: total(rows.filter(r => r.category === category)) }));
}
// Transparent comparison using the same category totals shown in the dashboard.
export function changes(data: MoneyDemo) {
  const previous = breakdown(data.previous);
  return breakdown(data.expenses).map((row, i) => ({
    ...row, previous: previous[i].amount, change: row.amount - previous[i].amount,
  })).sort((a, b) => b.change - a.change);
}
export function loadMoneyDemo(key: string): MoneyDemo {
  try {
    const raw = localStorage.getItem(key);
    if (raw) {
      const data = JSON.parse(raw) as MoneyDemo;
      if (Array.isArray(data.expenses) && Array.isArray(data.previous) && Array.isArray(data.goals)
          && data.family && data.privacy && Number.isFinite(data.budget)) {
        const defaults = initialMoneyDemo();
        return { ...defaults, ...data, balance: data.balance ?? defaults.balance, upcoming: data.upcoming ?? defaults.upcoming };
      }
    }
  } catch { /* Storage may be unavailable. */ }
  return initialMoneyDemo();
}
export function saveMoneyDemo(key: string, data: MoneyDemo) {
  try { localStorage.setItem(key, JSON.stringify(data)); } catch { /* Remain usable in memory. */ }
}
export const rupees = (n: number) => new Intl.NumberFormat("en-IN", {
  style: "currency", currency: "INR", maximumFractionDigits: 0,
}).format(n);

export const insightCopy = {
  en: {
    budget: (spent: string, budget: string, gap: string) => `You spent ${spent} against your ${budget} budget. That is ${gap} over budget.`,
    within: (spent: string, budget: string, gap: string) => `You spent ${spent} of your ${budget} budget. ${gap} remains.`,
    increase: (category: string, amount: string) => `${category} rose by ${amount} compared with last month.`,
    goal: (name: string, amount: string) => `${amount} remains for ${name}.`,
  },
  hi: {
    budget: (spent: string, budget: string, gap: string) => `आपने ${budget} के बजट में ${spent} खर्च किए। यह बजट से ${gap} अधिक है।`,
    within: (spent: string, budget: string, gap: string) => `आपने ${budget} में से ${spent} खर्च किए। ${gap} बाकी हैं।`,
    increase: (category: string, amount: string) => `पिछले महीने की तुलना में ${category} का खर्च ${amount} बढ़ा।`,
    goal: (name: string, amount: string) => `${name} के लिए ${amount} और चाहिए।`,
  },
  kn: {
    budget: (spent: string, budget: string, gap: string) => `ನೀವು ${budget} ಬಜೆಟ್‌ಗೆ ${spent} ಖರ್ಚು ಮಾಡಿದ್ದೀರಿ. ಇದು ${gap} ಹೆಚ್ಚು.`,
    within: (spent: string, budget: string, gap: string) => `ನೀವು ${budget} ನಲ್ಲಿ ${spent} ಖರ್ಚು ಮಾಡಿದ್ದೀರಿ. ${gap} ಉಳಿದಿದೆ.`,
    increase: (category: string, amount: string) => `ಕಳೆದ ತಿಂಗಳಿಗೆ ಹೋಲಿಸಿದರೆ ${category} ವೆಚ್ಚ ${amount} ಹೆಚ್ಚಾಗಿದೆ.`,
    goal: (name: string, amount: string) => `${name} ಗುರಿಗೆ ಇನ್ನೂ ${amount} ಬೇಕು.`,
  },
};

// A comparison signal for review, not evidence of fraud.
export function spendingSurprises(data: MoneyDemo) {
  return changes(data).filter(row => row.previous > 0 && row.change >= 500 && row.change / row.previous >= 0.25);
}
