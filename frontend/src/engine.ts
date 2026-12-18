import raw from "./model.json?raw";
const model: {
  recovery: { base: number; trees: Tree[] }[];
  forest: Tree[];
  scale: number;
} = JSON.parse(raw);
type Tree = number | [number, number, Tree, Tree];
function evaluate(tree: Tree, x: number[], depth = false): number {
  if (typeof tree === "number") return tree;
  return (
    Number(depth) + evaluate(tree[x[tree[0]] <= tree[1] ? 2 : 3], x, depth)
  );
}
export function rank(x: number[]) {
  return model.recovery.map(
    (m) =>
      1 /
      (1 +
        Math.exp(
          -m.base -
            0.16 *
              (m.trees as Tree[]).reduce<number>(
                (s, t) => s + evaluate(t, x),
                0,
              ),
        )),
  );
}
export function anomaly(x: number[]) {
  const trees = model.forest as Tree[];
  return (
    2 **
    (-trees.reduce<number>((s, t) => s + evaluate(t, x, true), 0) /
      trees.length /
      model.scale)
  );
}
export function compare(seed: number) {
  let state = seed;
  function random() {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 4294967296;
  }
  const policies = [
    { count: 0, value: 0 },
    { count: 0, value: 0 },
  ];
  for (let i = 0; i < 1000; i++) {
    const h = 0.2 + 0.8 * random(),
      amount = 50 + Math.floor(random() * 14951),
      attempts = 1 + Math.floor(random() * 4),
      upi = Number(random() > 0.5);
    const fatigue = 0.12 * (attempts - 1);
    const outcomes = [
      0.09 + 0.84 * h - fatigue,
      0.57 + 0.17 * upi - 0.22 * Number(amount > 7000) - fatigue,
      0.18 + 0.04 * h,
    ].map((p) => random() < p);
    const scores = rank([h, amount, attempts, upi]);
    const choice = attempts >= 4 ? 2 : scores.indexOf(Math.max(...scores));
    [0, choice].forEach((action, index) => {
      if (outcomes[action]) {
        policies[index].count++;
        policies[index].value += amount;
      }
    });
  }
  return policies;
}
export type Entry = {
  state: "Ready" | "Unknown" | "Failed" | "Captured";
  attempts: number;
  debits: number;
  credits: number;
  events: string[];
};
export const fresh: Entry = {
  state: "Ready",
  attempts: 0,
  debits: 0,
  credits: 0,
  events: [],
};
export function simulate(e: Entry, action: string, amount: number): Entry {
  const log = (message: string) => [message, ...e.events].slice(0, 8);
  if (e.state === "Captured" || (e.state === "Unknown" && action !== "Verify"))
    return { ...e, events: log("Blocked · no new debit") };
  if (action === "Verify" && e.state !== "Unknown") return e;
  const attempts = e.attempts + Number(action !== "Verify");
  if (action === "Timeout")
    return {
      ...e,
      attempts,
      state: "Unknown",
      events: log("Confirmation lost · Alpha lookup required"),
    };
  if (action === "Decline")
    return {
      ...e,
      attempts,
      state: "Failed",
      events: log("Definitive decline · eligible for advice"),
    };
  return {
    state: "Captured",
    attempts,
    debits: amount,
    credits: amount,
    events: log(
      action === "Verify"
        ? "Alpha confirmed original debit"
        : "Capture confirmed",
    ),
  };
}
