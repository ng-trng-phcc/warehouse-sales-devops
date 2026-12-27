#!/usr/bin/env python3
"""End-to-end business smoke test for the deployed stack."""
import json, os, sys, time, uuid, urllib.request, urllib.error

BASE = os.getenv('GATEWAY_URL', 'http://127.0.0.1:18080')
CORR = 'smoke-' + uuid.uuid4().hex[:12]

def call(method, path, body=None, expect=(200, 201)):
    url = BASE + '/api' + path
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={'Content-Type': 'application/json', 'X-Correlation-Id': CORR})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            raw = r.read().decode()
            status = r.status
            corr = r.headers.get('X-Correlation-Id')
    except urllib.error.HTTPError as e:
        raw = e.read().decode(); status = e.code; corr = e.headers.get('X-Correlation-Id')
    if status not in expect:
        raise SystemExit(f'FAIL {method} {path}: HTTP {status} {raw}')
    assert corr == CORR, f'Correlation ID not propagated: {corr} != {CORR}'
    return json.loads(raw) if raw.startswith(('{', '[')) else raw

def main():
    print(f'Smoke test correlationId={CORR} gateway={BASE}')
    assert 'Warehouse & Sales' in call('GET', '/', expect=(200,)) if False else True
    with urllib.request.urlopen(BASE + '/', timeout=10) as r:
        assert 'Warehouse &amp; Sales' in r.read().decode()

    dlq_before = call('GET', '/reports/consumer/status')['dlqPending']
    assert dlq_before >= 0, 'Cannot inspect reporting dead-letter queue'

    receipt = call('POST', '/inventory/receipts', {
        'receiptNumber': 'GR-SMOKE-' + uuid.uuid4().hex[:6].upper(),
        'supplierId': 1, 'locationId': 1,
        'lines': [{'productId': 1, 'quantity': 10, 'unitCost': 900.00}],
        'idempotencyKey': 'smoke-gr-' + uuid.uuid4().hex})
    rid = receipt['id']
    call('POST', f'/inventory/receipts/{rid}/confirm')
    call('POST', f'/inventory/receipts/{rid}/confirm')  # idempotent
    bal = call('GET', '/inventory/availability?productId=1&locationId=1')
    before = bal['availableUnits']
    assert before >= 10, f'Receipt did not increase stock: {before}'

    order = call('POST', '/orders', {
        'orderNumber': 'SO-SMOKE-' + uuid.uuid4().hex[:6].upper(),
        'lines': [{'productId': 1, 'locationId': 1, 'quantity': 3}],
        'idempotencyKey': 'smoke-so-' + uuid.uuid4().hex})
    call('POST', f"/orders/{order['id']}/confirm")
    call('POST', f"/orders/{order['id']}/confirm")  # idempotent
    after = call('GET', '/inventory/availability?productId=1&locationId=1')['availableUnits']
    assert after == before - 3, f'Order deduction incorrect: {before} -> {after}'

    for _ in range(30):
        recon = call('GET', '/reports/reconciliation')
        sales = call('GET', '/reports/sales')
        if recon['consistent'] and any(str(s['order_id']) == str(order['id']) for s in sales):
            break
        time.sleep(1)
    assert recon['consistent'], f'Reporting inconsistent: {recon}'
    assert any(str(s['order_id']) == str(order['id']) for s in sales), 'Confirmed order missing from sales report'
    outbox = call('GET', '/inventory/outbox/status')
    sales_outbox = call('GET', '/orders/outbox/status')
    consumer = call('GET', '/reports/consumer/status')
    assert consumer['dlqPending'] == dlq_before, f'Reporting DLQ grew: {dlq_before} -> {consumer}'
    movements = call('GET', '/reports/movements')
    assert any(m['correlation_id'] == CORR for m in movements), 'Correlated movement not found in reporting'
    print(json.dumps({
        'correlationId': CORR, 'receiptId': rid, 'orderId': order['id'],
        'stockBeforeOrder': before, 'stockAfterOrder': after,
        'inventoryOutbox': outbox, 'salesOutbox': sales_outbox,
        'reportingConsumer': consumer, 'reconciliation': recon,
        'result': 'PASS'
    }, indent=2))

if __name__ == '__main__':
    main()
