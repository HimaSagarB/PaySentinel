"""Reproducible synthetic potential outcomes. No customer records or model downloads."""
from pathlib import Path
import json
import numpy as np
from sklearn.ensemble import GradientBoostingClassifier, IsolationForest

root = Path(__file__).resolve().parents[1]
rng = np.random.default_rng(6115)
# Inputs: recent same-method completion, ticket in INR, failures, UPI flag.
# Outcome columns: wait and retry, switch method, stop prompting (organic return).
def population(n):
    health = rng.uniform(.2, 1, n)
    amount = rng.integers(50, 15001, n)
    attempts = rng.integers(1, 5, n)
    upi = rng.integers(0, 2, n)
    x = np.column_stack([health, amount, attempts, upi])
    fatigue = .12 * (attempts - 1)
    p = np.column_stack([.09 + .84 * health - fatigue,
                         .57 + .17 * upi - .22 * (amount > 7000) - fatigue,
                         .18 + .04 * health])
    return x, (rng.random(p.shape) < p).astype(int)

def export(t, node=0):
    if t.children_left[node] < 0:
        return round(float(t.value[node].item()), 6)
    return [int(t.feature[node]), round(float(t.threshold[node]), 7),
            export(t, t.children_left[node]), export(t, t.children_right[node])]

x, y = population(18000)
test, truth = population(4000)
models, scores = [], []
for i in range(3):
    clf = GradientBoostingClassifier(n_estimators=24, max_depth=2, learning_rate=.16,
                                     random_state=7).fit(x, y[:, i])
    prior = y[:, i].mean()
    models.append(dict(base=float(np.log(prior/(1-prior))),
                       trees=[export(e[0].tree_) for e in clf.estimators_]))
    scores.append(clf.predict_proba(test)[:,1])
# Volume relative to baseline, refund share, payout share and shared links.
normal = np.column_stack([rng.lognormal(0,.32,6000), rng.beta(1,22,6000),
                          rng.beta(3,3,6000), rng.poisson(.25,6000)])
forest = IsolationForest(n_estimators=24, max_samples=64, random_state=27).fit(normal)
def path(t, node=0):
    if t.children_left[node] < 0:
        return round(float(c(t.n_node_samples[node])), 6)
    return [int(t.feature[node]), round(float(t.threshold[node]),7),
            path(t,t.children_left[node]),path(t,t.children_right[node])]
def c(n):
    return n-1 if n<=2 else 2*(np.log(n-1)+np.euler_gamma)-2*(n-1)/n
model = dict(version="PS-1", recovery=models, scale=c(64),
             forest=[path(e.tree_) for e in forest.estimators_])
for dest in ["frontend/src/model.json","backend/payment-core/src/main/resources/model.json"]:
    (root/dest).write_text(json.dumps(model,separators=(',',':'))+'\n',encoding="utf8")
choice = np.argmax(np.array(scores).T,axis=1)
cases = np.column_stack([np.ones(1200),rng.beta(1,22,1200),rng.beta(3,3,1200),rng.poisson(.25,1200)])
cases[:,0] = rng.lognormal(0,.32,len(cases))
cases[1000:,0] *= rng.uniform(1,6,200)
cases[1000:,1] += rng.uniform(.05,.6,200)
cases[1000:,3] += rng.integers(0,6,200)
flag = -forest.score_samples(cases) >= .58
print("Paired synthetic outcomes /4000. Always retry:",truth[:,0].sum(),
      "ranked:",truth[np.arange(len(test)),choice].sum())
print("AML (independent synthetic controls, diagnostic only):",flag[1000:].sum(),"of 200 injected;",flag[:1000].sum(),"of 1000 controls")
