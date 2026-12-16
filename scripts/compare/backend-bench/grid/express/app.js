const express = require('express');
const { body, validationResult } = require('express-validator');

const store = [];
for (let i = 1; i <= 1000; i++) {
  const lines = [];
  for (let j = 0; j < 20; j++) {
    lines.push({ sku: 'SKU-WIDGET-' + (i * 20 + j), description: 'Widget number ' + j + ' of order ' + i, quantity: 1 + (j % 5), unitPrice: 9.5 + j });
  }
  store.push({ id: i, customer: 'Customer ' + i, email: 'customer' + i + '@example.com',
    address: { street: '1 Main Street', city: 'Springfield', region: 'IL', postalCode: '62701', country: 'US' }, lines, total: total(lines) });
}
let ids = 1000;
function total(lines) { let t = 0; for (const l of lines) t += l.quantity * l.unitPrice; return t; }

const rules = [
  body('customer').isString(), body('email').isString(), body('address').isObject(),
  body('address.street').isString(), body('address.city').isString(), body('address.region').isString(),
  body('address.postalCode').isString(), body('address.country').isString(),
  body('lines').isArray(), body('lines.*.sku').isString().notEmpty(), body('lines.*.description').isString(),
  body('lines.*.quantity').isInt({ min: 1 }), body('lines.*.unitPrice').isFloat(),
];
const app = express();
app.disable('x-powered-by');
app.use(express.json());
app.post('/orders', rules, (req, res) => {
  if (!validationResult(req).isEmpty()) return res.status(400).json({ error: 'invalid order' });
  const n = req.body;
  res.json({ id: ++ids, customer: n.customer, email: n.email, address: n.address, lines: n.lines, total: total(n.lines) });
});
app.get('/orders/:id', (req, res) => {
  const o = store[Number(req.params.id) - 1];
  if (!o) return res.status(404).end();
  res.json(o);
});
app.get('/orders', (req, res) => {
  let limit = req.query.limit === undefined ? 20 : parseInt(req.query.limit, 10);
  if (Number.isNaN(limit)) limit = 20;
  res.json(store.slice(0, Math.max(0, limit)));
});
app.get('/hello', (req, res) => res.json({ message: 'Hello, v1' }));
app.listen(18080, '127.0.0.1');
