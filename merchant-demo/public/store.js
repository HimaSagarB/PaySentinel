const products = document.querySelector('#products');
const error = document.querySelector('#error');
let requestKey = sessionStorage.getItem('latest-purchase');
let submitting = false;
async function request(url, options) {
  const response = await fetch(url, options);
  const data = await response.json();
  if (!response.ok) throw new Error(data.error ?? 'Request failed.');
  return data;
}
function showError(e) { error.textContent = e.message; }
async function refresh() {
  if (!requestKey) return;
  try {
    const purchase = await request('/api/purchases/' + requestKey);
    document.querySelector('#receipt').hidden = false;
    document.querySelector('#purchase-state').textContent = purchase.status + ' · Order ' + purchase.orderId;
  } catch (e) { showError(e); }
}
try {
  for (const product of await request('/api/products')) {
    const card = document.createElement('article');
    const title = document.createElement('h2');title.textContent = product.name;
    const description = document.createElement('p');description.textContent = product.description;
    const price = document.createElement('strong');price.textContent = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' }).format(product.amountPaise / 100);
    const button = document.createElement('button');button.textContent = 'Buy in simulation';
    let pendingKey;
    button.onclick = async () => {
      if (submitting) return; submitting = true;button.disabled = true;error.textContent = '';
      try {
        pendingKey ??= crypto.randomUUID();
        const result = await request('/api/purchases', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ productId: product.id, requestKey: pendingKey }) });
        requestKey = result.requestKey;sessionStorage.setItem('latest-purchase', requestKey);window.open(result.checkoutUrl, '_self');
      } catch (e) { showError(e); } finally { submitting = false;button.disabled = false; }
    };
    card.append(title, description, price, button);products.append(card);
  }
} catch (e) { showError(e); }
document.querySelector('#refresh').onclick = refresh;
await refresh();
