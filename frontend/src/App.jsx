import React, { useEffect, useState, useCallback } from 'react';
import { get, post } from './api.js';

const NAV = ['Products', 'Suppliers', 'Warehouses', 'Inventory', 'Stock Operations', 'Sales Orders', 'Reports'];

function useLoad(path, deps = []) {
  const [data, setData] = useState([]);
  const [loading, setLoading] = useState(false);
  const reload = useCallback(async () => {
    setLoading(true);
    try {
      const result = await get(path);
      setData(Array.isArray(result) ? result : []);
    } finally { setLoading(false); }
  }, [path, ...deps]);
  useEffect(() => { reload().catch(() => {}); }, [reload]);
  return { data, loading, reload };
}

function Table({ rows, columns, empty = 'No records yet.' }) {
  if (!Array.isArray(rows) || rows.length === 0) return <p className="empty">{empty}</p>;
  const cols = columns || Object.keys(rows[0]);
  return (
    <div className="table-wrap">
      <table>
        <thead><tr>{cols.map(c => <th key={c}>{c}</th>)}</tr></thead>
        <tbody>
          {rows.map((r, i) => (
            <tr key={r.id || r.event_id || i}>
              {cols.map(c => <td key={c}>{format(r[c])}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function format(v) {
  if (v === null || v === undefined) return '—';
  if (typeof v === 'boolean') return v ? 'Yes' : 'No';
  if (Array.isArray(v)) return v.length + ' lines';
  if (typeof v === 'object') return JSON.stringify(v);
  return String(v);
}

function Form({ fields, submitLabel, onSubmit, submitting }) {
  const [values, setValues] = useState(() => Object.fromEntries(fields.map(f => [f.name, f.default ?? ''])));
  useEffect(() => {
    setValues(Object.fromEntries(fields.map(f => [f.name, f.default ?? ''])));
  }, [fields.map(f => f.name).join(',')]);
  return (
    <form className="form" onSubmit={async e => {
      e.preventDefault();
      const body = {};
      for (const f of fields) {
        let v = values[f.name];
        if (f.type === 'number') {
          if (v === '' || v === undefined) continue;
          v = Number(v);
        }
        if (f.required && (v === '' || v === undefined)) return;
        if (v !== '') body[f.name] = v;
      }
      await onSubmit(body);
    }}>
      <div className="form-grid">
        {fields.map(f => (
          <label key={f.name} className="field">
            <span>{f.label}{f.required ? ' *' : ''}</span>
            {f.options ? (
              <select value={values[f.name]} onChange={e => setValues({ ...values, [f.name]: e.target.value })} required={f.required}>
                <option value="">Select…</option>
                {f.options.map(o => <option key={o.value} value={o.value}>{o.label}</option>)}
              </select>
            ) : (
              <input
                type={f.type || 'text'}
                step={f.step}
                placeholder={f.placeholder || ''}
                value={values[f.name]}
                onChange={e => setValues({ ...values, [f.name]: e.target.value })}
                required={f.required}
              />
            )}
          </label>
        ))}
      </div>
      <button type="submit" disabled={submitting}>{submitLabel}</button>
    </form>
  );
}

function Panel({ title, children }) {
  return <section className="panel"><h2>{title}</h2>{children}</section>;
}

export default function App() {
  const [nav, setNav] = useState('Products');
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);

  const run = useCallback(async (fn, success) => {
    setBusy(true);
    try {
      const result = await fn();
      setNotice({ type: 'ok', text: success || 'Operation succeeded.' });
      return result;
    } catch (e) {
      setNotice({ type: 'err', text: `${e.message}${e.correlationId ? ` (correlation: ${e.correlationId})` : ''}` });
      return null;
    } finally { setBusy(false); }
  }, []);

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">Warehouse &amp; Sales</div>
        <div className="brand-sub">Operations Console</div>
        <nav>
          {NAV.map(item => <button key={item} className={nav === item ? 'active' : ''} onClick={() => { setNav(item); setNotice(null); }}>{item}</button>)}
        </nav>
        <div className="sidebar-foot">Gateway /api · Isolated demo</div>
      </aside>
      <main className="main">
        <header className="topbar">
          <h1>{nav}</h1>
          {notice && <div className={`notice ${notice.type}`} onClick={() => setNotice(null)}>{notice.text}</div>}
        </header>
        <div className="content">
          {nav === 'Products' && <Products run={run} busy={busy} />}
          {nav === 'Suppliers' && <Suppliers run={run} busy={busy} />}
          {nav === 'Warehouses' && <Warehouses run={run} busy={busy} />}
          {nav === 'Inventory' && <Inventory run={run} busy={busy} />}
          {nav === 'Stock Operations' && <StockOperations run={run} busy={busy} />}
          {nav === 'Sales Orders' && <SalesOrders run={run} busy={busy} />}
          {nav === 'Reports' && <Reports run={run} busy={busy} />}
        </div>
      </main>
    </div>
  );
}

function Products({ run, busy }) {
  const products = useLoad('/products');
  const categories = useLoad('/categories');
  const catOptions = categories.data.map(c => ({ value: c.id, label: `${c.code} — ${c.name}` }));
  return <>
    <Panel title="Products">
      <Table rows={products.data} columns={['id', 'sku', 'name', 'category_name', 'unit', 'unit_price', 'active']} />
    </Panel>
    <div className="two-col">
      <Panel title="Add product">
        <Form submitLabel="Create product" submitting={busy} fields={[
          { name: 'sku', label: 'SKU', required: true },
          { name: 'name', label: 'Name', required: true },
          { name: 'categoryId', label: 'Category', type: 'number', options: catOptions },
          { name: 'unit', label: 'Unit', default: 'pcs' },
          { name: 'unitPrice', label: 'Unit price', type: 'number', step: '0.01' },
        ]} onSubmit={async body => { const r = await run(() => post('/products', body), 'Product created.'); if (r) { products.reload(); categories.reload(); } }} />
      </Panel>
      <Panel title="Categories">
        <Table rows={categories.data} columns={['id', 'code', 'name']} />
        <Form submitLabel="Create category" submitting={busy} fields={[
          { name: 'code', label: 'Code', required: true },
          { name: 'name', label: 'Name', required: true },
        ]} onSubmit={async body => { const r = await run(() => post('/categories', body), 'Category created.'); if (r) categories.reload(); }} />
      </Panel>
    </div>
  </>;
}

function Suppliers({ run, busy }) {
  const suppliers = useLoad('/suppliers');
  return <>
    <Panel title="Suppliers">
      <Table rows={suppliers.data} columns={['id', 'code', 'name', 'contact_name', 'email', 'phone', 'active']} />
    </Panel>
    <Panel title="Add supplier">
      <Form submitLabel="Create supplier" submitting={busy} fields={[
        { name: 'code', label: 'Code', required: true },
        { name: 'name', label: 'Name', required: true },
        { name: 'contactName', label: 'Contact' },
        { name: 'email', label: 'Email' },
        { name: 'phone', label: 'Phone' },
      ]} onSubmit={async body => { const r = await run(() => post('/suppliers', body), 'Supplier created.'); if (r) suppliers.reload(); }} />
    </Panel>
  </>;
}

function Warehouses({ run, busy }) {
  const warehouses = useLoad('/warehouses');
  const locations = useLoad('/locations');
  const whOptions = warehouses.data.map(w => ({ value: w.id, label: `${w.code} — ${w.name}` }));
  return <>
    <Panel title="Storage locations (unit capacity)">
      <Table rows={locations.data} columns={['id', 'warehouse_code', 'code', 'name', 'capacity_units', 'active']} />
    </Panel>
    <div className="two-col">
      <Panel title="Add warehouse">
        <Form submitLabel="Create warehouse" submitting={busy} fields={[
          { name: 'code', label: 'Code', required: true },
          { name: 'name', label: 'Name', required: true },
          { name: 'address', label: 'Address' },
        ]} onSubmit={async body => { const r = await run(() => post('/warehouses', body), 'Warehouse created.'); if (r) { warehouses.reload(); locations.reload(); } }} />
      </Panel>
      <Panel title="Add storage location">
        <Form submitLabel="Create location" submitting={busy} fields={[
          { name: 'warehouseId', label: 'Warehouse', type: 'number', options: whOptions, required: true },
          { name: 'code', label: 'Code', required: true },
          { name: 'name', label: 'Name', required: true },
          { name: 'capacityUnits', label: 'Capacity (units)', type: 'number', required: true },
        ]} onSubmit={async body => { const r = await run(() => post('/locations', body), 'Location created.'); if (r) locations.reload(); }} />
      </Panel>
    </div>
  </>;
}

function Inventory({ run, busy }) {
  const balances = useLoad('/inventory/balances');
  const transactions = useLoad('/inventory/transactions');
  return <>
    <Panel title="Stock balances">
      <Table rows={balances.data} columns={['product_id', 'location_id', 'quantity_on_hand', 'version', 'updated_at']} />
    </Panel>
    <Panel title="Inventory transaction history (immutable)">
      <Table rows={transactions.data} columns={['id', 'type', 'reference_type', 'product_id', 'location_id', 'quantity_delta', 'quantity_before', 'quantity_after', 'correlation_id', 'created_at']} />
      {transactions.data.length > 0 && <Form submitLabel="Reverse selected transaction ID" submitting={busy}
        fields={[{ name: 'transactionId', label: 'Transaction UUID to reverse', required: true }]}
        onSubmit={async body => {
          const r = await run(() => post(`/inventory/reversals/${encodeURIComponent(body.transactionId)}`, {}), 'Reversal transaction created.');
          if (r) { balances.reload(); transactions.reload(); }
        }} />}
    </Panel>
  </>;
}

function StockOperations({ run, busy }) {
  const receipts = useLoad('/inventory/receipts');
  const issues = useLoad('/inventory/issues');
  const adjustments = useLoad('/inventory/adjustments');
  const products = useLoad('/products');
  const suppliers = useLoad('/suppliers');
  const locations = useLoad('/locations');
  const prodOptions = products.data.map(p => ({ value: p.id, label: `${p.sku} — ${p.name}` }));
  const supOptions = suppliers.data.map(s => ({ value: s.id, label: `${s.code} — ${s.name}` }));
  const locOptions = locations.data.map(l => ({ value: l.id, label: `${l.code} — ${l.name} (cap ${l.capacity_units})` }));

  return <>
    <div className="two-col">
      <Panel title="Create goods receipt">
        <Form submitLabel="Create draft receipt" submitting={busy} fields={[
          { name: 'receiptNumber', label: 'Receipt number' },
          { name: 'supplierId', label: 'Supplier', type: 'number', options: supOptions, required: true },
          { name: 'locationId', label: 'Location', type: 'number', options: locOptions, required: true },
          { name: 'productId', label: 'Product', type: 'number', options: prodOptions, required: true },
          { name: 'quantity', label: 'Quantity', type: 'number', required: true },
          { name: 'unitCost', label: 'Unit cost', type: 'number', step: '0.01' },
        ]} onSubmit={async f => {
          const body = {
            receiptNumber: f.receiptNumber || undefined,
            supplierId: f.supplierId, locationId: f.locationId,
            lines: [{ productId: f.productId, quantity: f.quantity, unitCost: f.unitCost }],
            idempotencyKey: `ui-receipt-${Date.now()}`
          };
          const r = await run(() => post('/inventory/receipts', body), 'Draft receipt created.');
          if (r) receipts.reload();
        }} />
      </Panel>
      <Panel title="Goods receipts">
        <Table rows={receipts.data} columns={['receipt_number', 'supplier_id', 'location_id', 'status', 'confirmed_at']} />
        {receipts.data.filter(r => r.status === 'DRAFT').map(r => (
          <button key={r.id} className="action" disabled={busy} onClick={async () => {
            const res = await run(() => post(`/inventory/receipts/${r.id}/confirm`, {}), `Receipt ${r.receipt_number} confirmed; stock increased.`);
            if (res) receipts.reload();
          }}>Confirm {r.receipt_number}</button>
        ))}
      </Panel>
    </div>
    <div className="two-col">
      <Panel title="Create stock issue (direct deduction)">
        <Form submitLabel="Create issue" submitting={busy} fields={[
          { name: 'issueNumber', label: 'Issue number' },
          { name: 'locationId', label: 'Location', type: 'number', options: locOptions, required: true },
          { name: 'productId', label: 'Product', type: 'number', options: prodOptions, required: true },
          { name: 'quantity', label: 'Quantity', type: 'number', required: true },
          { name: 'note', label: 'Note' },
        ]} onSubmit={async f => {
          const r = await run(() => post('/inventory/issues', {
            issueNumber: f.issueNumber || undefined, locationId: f.locationId,
            lines: [{ productId: f.productId, quantity: f.quantity }], note: f.note,
            idempotencyKey: `ui-issue-${Date.now()}`
          }), 'Issue confirmed; stock deducted.');
          if (r) issues.reload();
        }} />
      </Panel>
      <Panel title="Stock adjustments">
        <Form submitLabel="Apply adjustment" submitting={busy} fields={[
          { name: 'locationId', label: 'Location', type: 'number', options: locOptions, required: true },
          { name: 'productId', label: 'Product', type: 'number', options: prodOptions, required: true },
          { name: 'quantityDelta', label: 'Delta (+ / -)', type: 'number', required: true },
          { name: 'reason', label: 'Reason', required: true },
        ]} onSubmit={async f => {
          const r = await run(() => post('/inventory/adjustments', {
            ...f, idempotencyKey: `ui-adjust-${Date.now()}`
          }), 'Adjustment applied.');
          if (r) adjustments.reload();
        }} />
        <Table rows={issues.data} columns={['issue_number', 'location_id', 'status', 'created_at']} empty="No issues yet." />
        <Table rows={adjustments.data} columns={['id', 'product_id', 'location_id', 'quantity_delta', 'reason', 'created_at']} empty="No adjustments yet." />
      </Panel>
    </div>
  </>;
}

function SalesOrders({ run, busy }) {
  const orders = useLoad('/orders');
  const products = useLoad('/products');
  const locations = useLoad('/locations');
  const prodOptions = products.data.map(p => ({ value: p.id, label: `${p.sku} — ${p.name} (${p.unit_price})` }));
  const locOptions = locations.data.map(l => ({ value: l.id, label: `${l.code} — ${l.name}` }));
  return <>
    <div className="two-col">
      <Panel title="Create sales order">
        <Form submitLabel="Create draft order" submitting={busy} fields={[
          { name: 'orderNumber', label: 'Order number' },
          { name: 'customerReference', label: 'Reference' },
          { name: 'productId', label: 'Product', type: 'number', options: prodOptions, required: true },
          { name: 'locationId', label: 'Pick location', type: 'number', options: locOptions, required: true },
          { name: 'quantity', label: 'Quantity', type: 'number', required: true },
          { name: 'unitPrice', label: 'Unit price (override)', type: 'number', step: '0.01' },
        ]} onSubmit={async f => {
          const r = await run(() => post('/orders', {
            orderNumber: f.orderNumber || undefined,
            customerReference: f.customerReference || undefined,
            lines: [{ productId: f.productId, locationId: f.locationId, quantity: f.quantity, unitPrice: f.unitPrice }],
            idempotencyKey: `ui-order-${Date.now()}`
          }), 'Sales order created.');
          if (r) orders.reload();
        }} />
      </Panel>
      <Panel title="Sales orders">
        <Table rows={orders.data} columns={['order_number', 'status', 'total_amount', 'lines', 'created_at', 'confirmed_at']} />
        {orders.data.filter(o => o.status === 'DRAFT' || o.status === 'FAILED').map(o => (
          <button key={o.id} className="action" disabled={busy} onClick={async () => {
            const r = await run(() => post(`/orders/${o.id}/confirm`, {}), `Order ${o.order_number} confirmed; stock deducted.`);
            if (r) orders.reload();
          }}>Confirm {o.order_number}</button>
        ))}
      </Panel>
    </div>
  </>;
}

function Reports({ run, busy }) {
  const [report, setReport] = useState({});
  const refresh = useCallback(async () => {
    try {
      const [movements, summary, sales, reconciliation, status] = await Promise.all([
        get('/reports/movements'), get('/reports/summary'), get('/reports/sales'),
        get('/reports/reconciliation'), get('/reports/consumer/status')
      ]);
      setReport({ movements, summary, sales, reconciliation, status });
    } catch (e) { setReport({ error: e.message }); }
  }, []);
  useEffect(() => { refresh(); }, [refresh]);
  return <>
    <button className="action" onClick={refresh}>Refresh reports</button>
    {report.error && <p className="notice err">{report.error}</p>}
    <div className="two-col">
      <Panel title="Reconciliation & consumer status">
        <pre className="json">{JSON.stringify({ reconciliation: report.reconciliation, consumer: report.status }, null, 2)}</pre>
      </Panel>
      <Panel title="Stock summary (event-derived)">
        <Table rows={report.summary} columns={['product_id', 'location_id', 'total_received', 'total_issued', 'total_adjusted', 'total_deducted', 'net_change']} />
      </Panel>
    </div>
    <Panel title="Confirmed sales orders (event-derived)">
      <Table rows={report.sales} columns={['order_number', 'total_amount', 'line_count', 'confirmed_at']} />
    </Panel>
    <Panel title="Inventory movements (event-derived)">
      <Table rows={report.movements} columns={['movement_type', 'product_id', 'location_id', 'quantity_delta', 'correlation_id', 'occurred_at']} />
    </Panel>
  </>;
}
