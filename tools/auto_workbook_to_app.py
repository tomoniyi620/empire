"""Build the Automobile tabs of the app (auto-schema.json) and their starting data (auto-seed.json)
from the Empire Auto Operations workbook. Run from the empire folder:

  pip install openpyxl
  python tools/auto_workbook_to_app.py --auto "Empire Auto Operations Worksheet v2 (with Fleet).xlsx"

Each workbook tab becomes an app tab named Auto_<Tab> (e.g. Auto_Vehicles), shown in the admin
site under Automobile. The app imports auto-seed.json once, while the Automobile tabs are empty.
Calculated (grey) columns are worked out by AutoCalculator.java, not stored.
"""
import openpyxl, re, json, datetime, warnings, argparse, zipfile, os
from openpyxl.utils import get_column_letter, column_index_from_string
warnings.filterwarnings('ignore')
ap = argparse.ArgumentParser(description='Build the Automobile app tabs from the Empire Auto workbook.')
ap.add_argument('--auto', required=True, help='Empire Auto Operations Worksheet v2 (with Fleet).xlsx')
ap.add_argument('--out', default='backend/src/main/resources/ops', help='output folder')
args = ap.parse_args()
wbf = openpyxl.load_workbook(args.auto)
wbv = openpyxl.load_workbook(args.auto, data_only=True)

# Workbook tab -> (app tab, title)
TABS = [
    ('Vehicles', 'Auto_Vehicles', 'Vehicles'),
    ('Sales', 'Auto_Sales', 'Car sales'),
    ('Buyer Payments', 'Auto_Buyer_Payments', 'Buyer payments'),
    ('Expenses', 'Auto_Expenses', 'Expenses'),
    ('Supplier Payments', 'Auto_Supplier_Payments', 'Supplier payments'),
    ('Quotations', 'Auto_Quotations', 'Quotations'),
    ('Invoices', 'Auto_Invoices', 'Invoices'),
    ('Fleet Cars', 'Auto_Fleet_Cars', 'Fleet cars'),
    ('Payments from Vendors', 'Auto_Vendor_Payments', 'Payments from vendors'),
    ('Payments to Clients', 'Auto_Client_Payments', 'Payments to clients'),
    ('Loans', 'Auto_Loans', 'Loans'),
    ('Repayments', 'Auto_Repayments', 'Loan repayments'),
]
APP = {w: a for w, a, _ in TABS}
# Receipt numbers the workbook works out from the row (RB-0001, RF-0001) become the row's ID in the app.
RECEIPT_IDS = {'Buyer Payments': 'J', 'Payments from Vendors': 'M'}
# Sales has no ID column: each car is sold once, so the Car ID is the row's key.
KEY_COLS = {'Sales': 'car_id'}


def read_validations(path):
    out = []
    with zipfile.ZipFile(path) as z:
        wbx = z.read('xl/workbook.xml').decode('utf8'); rels = z.read('xl/_rels/workbook.xml.rels').decode('utf8')
        sheets = re.findall(r'<sheet [^>]*name="([^"]+)"[^>]*r:id="([^"]+)"', wbx)
        rmap = dict(re.findall(r'Id="([^"]+)"[^>]*Target="([^"]+)"', rels))
        for name, rid in sheets:
            p = 'xl/' + rmap[rid].lstrip('/').replace('xl/', '')
            x = z.read(p).decode('utf8')
            for m in re.finditer(r'<(?:x14:)?dataValidation\b([^>]*)>(.*?)</(?:x14:)?dataValidation>', x, re.S):
                attrs, body = m.group(1), m.group(2)
                f = re.search(r'<(?:xm:f|formula1)>(.*?)</(?:xm:f|formula1)>', body)
                sq = re.search(r'<xm:sqref>(.*?)</xm:sqref>', body) or re.search(r'sqref="([^"]+)"', attrs)
                if f and sq: out.append((name.replace('&amp;', '&'), sq.group(1), f.group(1).replace('&amp;', '&').replace('&quot;', '"')))
    return out


val_of = {}
for s, sq, f in read_validations(args.auto):
    for rng in sq.split():
        m1 = re.match(r'([A-Z]+)(\d+)', rng)
        if not m1 or int(m1.group(2)) > 6: continue
        c1 = m1.group(1); c2 = re.match(r'.*:([A-Z]+)', rng)
        c2 = c2.group(1) if c2 else c1
        for ci in range(column_index_from_string(c1), column_index_from_string(c2) + 1):
            val_of[(s, get_column_letter(ci))] = f

st = wbv['Settings']


def settings_list(col, r1, r2):
    vals = [st[f'{col}{r}'].value for r in range(r1, r2 + 1)]
    return [str(v).strip() for v in vals if v not in (None, '')]


def options_from(f):
    f = f.strip()
    if f.startswith('"'): return [x.strip() for x in f.strip('"').split(',')]
    m = re.match(r"=?'?([^'!]+)'?!\$?([A-Z]+)\$?(\d+):\$?([A-Z]+)\$?(\d+)", f)
    if not m: return None
    sheet, c, r1, _, r2 = m.groups()
    if sheet == 'Settings': return settings_list(c, int(r1), int(r2))
    if sheet in APP: return {'sheet': APP[sheet], 'wcol': c}
    return None


def slug(h):
    h = h.replace('₦', '').replace('$', ' usd ')
    s = re.sub(r'[^a-zA-Z0-9]+', '_', h).strip('_').lower()
    return s or 'col'


PREFIX_RE = re.compile(r'=IF\(.*"([A-Z]+-)"&TEXT\(ROW\(\)-4,"(0+)"\)\)')
sheets = []; refs = []
for wname, aname, title in TABS:
    wf = wbf[wname]; wv = wbv[wname]
    cols = []; seen = {}; prefix = None; digits = 4
    for ci in range(1, wf.max_column + 1):
        h = wf.cell(4, ci).value
        if h in (None, ''): continue
        h = str(h).strip(); L = get_column_letter(ci)
        f5 = wf.cell(5, ci).value
        isf = isinstance(f5, str) and f5.startswith('=')
        k = slug(h)
        if k in seen: seen[k] += 1; k = f'{k}_{seen[k]}'
        else: seen[k] = 1
        if '₦' in h or '$' in h: t = 'money'
        elif '%' in h or 'Rate' in h and 'Interest' in h: t = 'percent'
        elif 'Date' in h or h in ('Valid Until', 'Due Date', 'Next Due Date'): t = 'date'
        elif h in ('Valid (days)', 'Term (Months)', 'Months Due', 'Days in Stock', 'Payments Made'): t = 'number'
        else: t = 'text'
        if h in ('Rate (₦/$)', 'Amount (in currency)'): t = 'number'
        col = {'key': k, 'label': h, 'col': L, 'input': not isf, 'type': t}
        m = PREFIX_RE.match(str(f5)) if isf else None
        if m and prefix is None and ci == 1:
            prefix, digits = m.group(1), len(m.group(2)); col['id'] = True
        if wname in RECEIPT_IDS and L == RECEIPT_IDS[wname]:
            m = PREFIX_RE.match(str(f5))
            prefix, digits = m.group(1), len(m.group(2)); col['id'] = True
        f = val_of.get((wname, L))
        if f and not isf:
            o = options_from(f)
            if isinstance(o, list) and o:
                col['options'] = o
                col['type'] = 'yesno' if o == ['Yes', 'No'] else 'select'
            elif isinstance(o, dict):
                refs.append((col, o)); col['type'] = 'ref'
        if col['type'] == 'text' and 'Yes/No' in h: col['type'] = 'yesno'; col['options'] = ['Yes', 'No']
        cols.append(col)
    trig = None
    sh = {'name': aname, 'title': title, 'book': 'auto', 'prefix': prefix, 'digits': digits, 'columns': cols}
    if prefix:
        # the first typed-in column starts a row (as the workbook's ID formula does)
        trig = next(c['key'] for c in cols if c['input'])
    sh['trigger'] = trig
    if wname in KEY_COLS: sh['keyCol'] = KEY_COLS[wname]
    sheets.append(sh)

# references to another tab's column (e.g. Car ID picks from Vehicles)
for col, o in refs:
    col['ref'] = {'sheet': o['sheet'], 'col': o['wcol']}
for s in sheets:
    for c in s['columns']:
        if c['label'] == 'Car ID / Fleet Car ID':
            c['type'] = 'text'; c.pop('ref', None)  # a car sale or a fleet car: typed, not picked
            continue
        if c['type'] == 'text' and re.match(r'(Fleet )?Car ID', c['label']) and c['input']:
            c['type'] = 'ref'
            c['ref'] = {'sheet': 'Auto_Fleet_Cars' if c['label'].startswith('Fleet') else 'Auto_Vehicles', 'col': 'A'}
        if c['type'] == 'text' and c['label'] == 'Loan ID' and c['input']:
            c['type'] = 'ref'; c['ref'] = {'sheet': 'Auto_Loans', 'col': 'A'}

# ---- App-only Automobile tabs: the people the business deals with (picked in quotes, invoices,
# sales and fleet cars, so their phone and address fill in), and payment voucher numbers.
def a(key, label, col, typ, inp=True, **kw):
    d = {'key': key, 'label': label, 'col': col, 'input': inp, 'type': typ}
    d.update(kw); return d


BANK = [a('bank_name', 'Bank', 'H', 'text'), a('account_name', 'Account name', 'I', 'text'), a('account_number', 'Account number', 'J', 'text')]
PARTY_TABS = [
    {'name': 'Auto_Customers', 'title': 'Customers', 'book': 'auto', 'prefix': 'CUS-', 'digits': 4, 'trigger': 'full_name',
     'cards': ['phone', 'cars_bought', 'balance_owed'], 'columns': [
        a('customer_id', 'Customer ID', 'A', 'text', False, id=True), a('full_name', 'Full name', 'B', 'text'),
        a('phone', 'Phone / WhatsApp', 'C', 'text'), a('email', 'Email', 'D', 'text'), a('address', 'Address', 'E', 'text'),
        a('id_type_number', 'ID type and number (NIN, licence, passport)', 'F', 'text'), a('notes', 'Notes', 'G', 'text'),
        a('address_email', 'Address / email (for documents)', 'K', 'text', False),
        a('cars_bought', 'Cars bought', 'L', 'number', False), a('total_bought', 'Total bought (₦)', 'M', 'money', False),
        a('balance_owed', 'Balance still owed (₦)', 'N', 'money', False), a('open_quotes', 'Open quotes', 'O', 'number', False),
        a('unpaid_invoices', 'Unpaid on invoices (₦)', 'P', 'money', False)]},
    {'name': 'Auto_Vendors', 'title': 'Vendors (fleet operators)', 'book': 'auto', 'prefix': 'VEN-', 'digits': 4, 'trigger': 'vendor_name',
     'cards': ['phone', 'fleet_cars', 'arrears'], 'columns': [
        a('vendor_id', 'Vendor ID', 'A', 'text', False, id=True), a('vendor_name', 'Vendor / fleet operator', 'B', 'text'),
        a('contact_person', 'Contact person', 'C', 'text'), a('phone', 'Phone / WhatsApp', 'D', 'text'), a('email', 'Email', 'E', 'text'),
        a('address', 'Address', 'F', 'text'), a('notes', 'Notes', 'G', 'text'), *BANK,
        a('address_email', 'Address / email (for documents)', 'K', 'text', False),
        a('fleet_cars', 'Fleet cars with them', 'L', 'number', False), a('collected', 'Collected from them (₦)', 'M', 'money', False),
        a('arrears', 'They owe (arrears) (₦)', 'N', 'money', False)]},
    {'name': 'Auto_Clients', 'title': 'Clients (car owners)', 'book': 'auto', 'prefix': 'CLI-', 'digits': 4, 'trigger': 'client_name',
     'cards': ['phone', 'fleet_cars', 'still_owed'], 'columns': [
        a('client_id', 'Client ID', 'A', 'text', False, id=True), a('client_name', 'Client / car owner', 'B', 'text'),
        a('phone', 'Phone / WhatsApp', 'C', 'text'), a('email', 'Email', 'D', 'text'), a('address', 'Address', 'E', 'text'),
        a('notes', 'Notes', 'G', 'text'), *BANK,
        a('address_email', 'Address / email (for documents)', 'K', 'text', False),
        a('bank_details', 'Bank details (for documents)', 'O', 'text', False),
        a('fleet_cars', 'Cars in fleet', 'L', 'number', False), a('paid_to_client', 'Paid to them (₦)', 'M', 'money', False),
        a('still_owed', 'Still owed to them (₦)', 'N', 'money', False)]},
    {'name': 'Auto_Suppliers', 'title': 'Suppliers', 'book': 'auto', 'prefix': 'SUP-', 'digits': 4, 'trigger': 'supplier_name',
     'cards': ['supplier_type', 'phone', 'total_paid'], 'columns': [
        a('supplier_id', 'Supplier ID', 'A', 'text', False, id=True), a('supplier_name', 'Supplier', 'B', 'text'),
        a('supplier_type', 'Supplier type', 'C', 'select'), a('contact_person', 'Contact person', 'D', 'text'),
        a('phone', 'Phone / WhatsApp', 'E', 'text'), a('email', 'Email', 'F', 'text'), a('address', 'Address / country', 'G', 'text'),
        *BANK, a('notes', 'Notes', 'K', 'text'),
        a('address_email', 'Address / email (for documents)', 'L', 'text', False),
        a('total_paid', 'Total paid to them (₦)', 'M', 'money', False), a('payments', 'Payments', 'N', 'number', False)]},
]
_by = {sh['name']: sh for sh in sheets}
for c in PARTY_TABS[3]['columns']:
    if c['key'] == 'supplier_type':
        c['options'] = next(x for x in _by['Auto_Supplier_Payments']['columns'] if x['key'] == 'supplier_type').get('options', [])
sheets += PARTY_TABS


def link(sheet, key, target, col='B', fill=None):
    c = next(x for x in _by[sheet]['columns'] if x['key'] == key)
    c['type'] = 'ref'; c['ref'] = {'sheet': target, 'col': col}
    c.pop('options', None)
    if fill: c['fill'] = fill


link('Auto_Quotations', 'customer_name', 'Auto_Customers', fill={'phone': 'phone', 'address_email': 'address_email'})
link('Auto_Invoices', 'bill_to', 'Auto_Customers', fill={'phone': 'phone', 'address_email': 'address_email'})
link('Auto_Sales', 'buyer_name', 'Auto_Customers', fill={'buyer_phone': 'phone'})
link('Auto_Fleet_Cars', 'client_car_owner', 'Auto_Clients', fill={'client_phone': 'phone', 'client_bank_details': 'bank_details'})
link('Auto_Fleet_Cars', 'vendor_fleet_operator', 'Auto_Vendors')
link('Auto_Supplier_Payments', 'supplier_name', 'Auto_Suppliers', fill={'supplier_type': 'supplier_type'})

# Payments made on a fleet client's (car owner's) behalf: maintenance, insurance and the like, recovered from
# their monthly share or paid back directly; and the monthly client statement made at the end of each month.
# (The keys keep the word "loan"; everything the user sees says "payment on their behalf".)
LOAN_PURPOSES = ['Maintenance / repairs', 'Insurance', 'Vehicle papers / licence', 'Tyres / battery', 'Tracking device',
                 'Accident repairs', 'Cash advance', 'Other']
sheets += [
    {'name': 'Auto_Client_Loans', 'title': "Payments on clients' behalf", 'book': 'auto', 'prefix': 'PB-', 'digits': 4, 'trigger': 'client',
     'cards': ['purpose', 'fleet_car_id', 'balance', 'status'], 'columns': [
        a('loan_no', 'Payment No.', 'A', 'text', False, id=True),
        a('client', 'Client (car owner)', 'B', 'ref', ref={'sheet': 'Auto_Clients', 'col': 'B'}),
        a('fleet_car_id', 'Fleet car', 'C', 'ref', ref={'sheet': 'Auto_Fleet_Cars', 'col': 'A'}),
        a('date_given', 'Date paid', 'D', 'date'),
        a('purpose', 'Purpose', 'E', 'select', options=LOAN_PURPOSES),
        a('description', 'Details (what it paid for)', 'F', 'text'),
        a('amount', 'Amount paid on their behalf (₦)', 'G', 'money'),
        a('charge_pct', 'Charge (% of amount, 0 if none)', 'H', 'percent'),
        a('repayment_method', 'How we get it back', 'I', 'select', options=['Deducted from monthly share', 'Client pays directly']),
        a('monthly_instalment', 'Monthly amount to recover (₦)', 'J', 'money'),
        a('first_repayment_month', 'First month to recover (any date in the month)', 'K', 'date'),
        a('paid_by_company_to', 'Paid to (mechanic, insurer...)', 'L', 'text'),
        a('notes', 'Notes', 'M', 'text'),
        a('total_due', 'Total to recover (₦)', 'N', 'money', False),
        a('repaid', 'Recovered so far (₦)', 'O', 'money', False),
        a('balance', 'Balance owed by client (₦)', 'P', 'money', False),
        a('expected_by_now', 'Should be recovered by now (₦)', 'Q', 'money', False),
        a('arrears', 'Behind by (₦)', 'R', 'money', False),
        a('status', 'Status', 'S', 'text', False)]},
    {'name': 'Auto_Client_Loan_Repayments', 'title': "Clients' repayments (paid back directly)", 'book': 'auto', 'prefix': 'PBR-', 'digits': 4,
     'trigger': 'loan_no', 'cards': ['client', 'amount', 'date_paid'], 'columns': [
        a('repayment_no', 'Repayment No.', 'A', 'text', False, id=True),
        a('loan_no', 'Payment on their behalf', 'B', 'ref', ref={'sheet': 'Auto_Client_Loans', 'col': 'A'}),
        a('date_paid', 'Date paid', 'C', 'date'), a('amount', 'Amount (₦)', 'D', 'money'),
        a('payment_method', 'Payment method', 'E', 'select', options=['Bank Transfer', 'Cash', 'POS', 'Cheque']),
        a('reference', 'Reference', 'F', 'text'), a('notes', 'Notes', 'G', 'text'),
        a('client', 'Client', 'H', 'text', False)]},
    {'name': 'Auto_Client_Statements', 'title': 'Client statements', 'book': 'auto', 'prefix': 'ST-', 'digits': 4, 'trigger': 'client',
     'cards': ['month', 'owed_to_client', 'loan_balance', 'sent'], 'columns': [
        a('statement_no', 'Statement No.', 'A', 'text', False, id=True),
        a('client', 'Client (car owner)', 'B', 'ref', ref={'sheet': 'Auto_Clients', 'col': 'B'}),
        a('month', 'Month (any date in the month)', 'C', 'date'),
        a('sent', 'Sent to client? (Yes/No)', 'D', 'yesno', options=['Yes', 'No']),
        a('sent_on', 'Date sent', 'E', 'date'), a('notes', 'Notes', 'F', 'text'),
        a('owed_to_client', 'Owed to client at month end (₦)', 'G', 'money', False),
        a('loan_balance', 'Payments on their behalf still owed at month end (₦)', 'H', 'money', False),
        a('status', 'Status', 'I', 'text', False)]},
]
_by = {sh['name']: sh for sh in sheets}
_cp = _by['Auto_Client_Payments']['columns']
_at = next(i for i, c in enumerate(_cp) if c['key'] == 'deduction_details') + 1
_cp[_at:_at] = [a('loan_no', 'Payment on their behalf recovered here', 'M', 'ref', ref={'sheet': 'Auto_Client_Loans', 'col': 'A'}),
                a('loan_repayment', 'Amount recovered for it (₦)', 'N', 'money')]

# Marketers who bring buyers, car owners and fleet operators. No fixed commission: staff record the amount
# agreed for each referral, and every payment to the marketer.
PAY_METHODS = ['Bank Transfer', 'Cash', 'POS', 'Cheque']
sheets += [
    {'name': 'Auto_Marketers', 'title': 'Marketers', 'book': 'auto', 'prefix': 'AMK-', 'digits': 4, 'trigger': 'name',
     'cards': ['phone', 'referrals', 'balance_owed'], 'columns': [
        a('marketer_id', 'Marketer ID', 'A', 'text', False, id=True), a('name', 'Full name', 'B', 'text'),
        a('phone', 'Phone / WhatsApp', 'C', 'text'), a('email', 'Email', 'D', 'text'), a('address', 'Address', 'E', 'text'),
        a('status', 'Status', 'F', 'select', options=['Active', 'Inactive']), a('notes', 'Notes', 'G', 'text'), *BANK,
        a('referrals', 'Referrals', 'K', 'number', False), a('closed', 'Closed (sale or contract)', 'L', 'number', False),
        a('commission_agreed', 'Commission agreed on closed referrals (₦)', 'M', 'money', False),
        a('paid', 'Paid to them (₦)', 'N', 'money', False), a('balance_owed', 'Still owed to them (₦)', 'O', 'money', False)]},
    {'name': 'Auto_Marketer_Referrals', 'title': 'Marketer referrals', 'book': 'auto', 'prefix': 'AMR-', 'digits': 4, 'trigger': 'marketer',
     'cards': ['marketer', 'status', 'commission_agreed'], 'columns': [
        a('referral_no', 'Referral No.', 'A', 'text', False, id=True), a('date', 'Date', 'B', 'date'),
        a('marketer', 'Marketer', 'C', 'ref', ref={'sheet': 'Auto_Marketers', 'col': 'B'}),
        a('person_name', 'Person referred', 'D', 'text'), a('person_phone', 'Their phone', 'E', 'text'),
        a('interest', 'Looking for', 'F', 'select', options=['Buy a car', 'Fleet management (car owner)', 'Operate fleet cars (vendor)', 'Other']),
        a('details', 'Details (car wanted, budget...)', 'G', 'text'),
        a('status', 'Status', 'H', 'select', options=['New', 'Contacted', 'Closed - car sold', 'Closed - contract signed', 'Lost']),
        a('car_id', 'Car sold / fleet car (if any)', 'I', 'text'),
        a('commission_agreed', 'Commission agreed (₦)', 'J', 'money'), a('notes', 'Notes', 'K', 'text'),
        a('paid', 'Paid on this referral (₦)', 'L', 'money', False), a('balance', 'Still to pay on it (₦)', 'M', 'money', False)]},
    {'name': 'Auto_Marketer_Payments', 'title': 'Marketer payments', 'book': 'auto', 'prefix': 'AMP-', 'digits': 4, 'trigger': 'marketer',
     'cards': ['marketer', 'amount', 'date_paid'], 'columns': [
        a('payment_no', 'Payment No.', 'A', 'text', False, id=True), a('date_paid', 'Date paid', 'B', 'date'),
        a('marketer', 'Marketer', 'C', 'ref', ref={'sheet': 'Auto_Marketers', 'col': 'B'}),
        a('referral_no', 'For referral (optional)', 'D', 'ref', ref={'sheet': 'Auto_Marketer_Referrals', 'col': 'A'}),
        a('amount', 'Amount paid (₦)', 'E', 'money'), a('payment_method', 'Payment method', 'F', 'select', options=PAY_METHODS),
        a('reference', 'Reference', 'G', 'text'), a('notes', 'Notes', 'H', 'text')]},
]

# Automobile employees and payroll, as the solar Employees and Payroll tabs. Pay and bank details are
# admin-only columns; the Payroll tab is for admins only.
sheets += [
    {'name': 'Auto_Employees', 'title': 'Employees', 'book': 'auto', 'prefix': 'AEM-', 'digits': 4, 'trigger': 'full_name',
     'cards': ['job_title', 'status'], 'columns': [
        a('employee_id', 'Employee ID', 'A', 'text', False, id=True), a('full_name', 'Full name', 'B', 'text'),
        a('job_title', 'Job title', 'C', 'text'),
        a('employment_type', 'Employment type', 'D', 'select', options=['Full-time', 'Part-time', 'Contract', 'Consultant']),
        a('start_date', 'Start date', 'E', 'date'), a('status', 'Status', 'F', 'select', options=['Active', 'On leave', 'Left']),
        a('phone', 'Phone', 'G', 'text'), a('email', 'Email', 'H', 'text'),
        a('monthly_basic_salary', 'Monthly basic salary (₦)', 'I', 'money', adminOnly=True),
        a('bank_name', 'Bank', 'J', 'text', adminOnly=True), a('account_no', 'Account number', 'K', 'text', adminOnly=True),
        a('end_date', 'End date', 'L', 'date'), a('notes', 'Notes', 'M', 'text'),
        a('gross_pay_this_year', 'Gross pay this year (₦)', 'N', 'money', False, adminOnly=True),
        a('net_pay_this_year', 'Net pay this year (₦)', 'O', 'money', False, adminOnly=True)]},
    {'name': 'Auto_Payroll', 'title': 'Payroll', 'book': 'auto', 'prefix': 'APS-', 'digits': 4, 'trigger': 'employee',
     'cards': ['employee', 'net_pay', 'status'], 'columns': [
        a('payslip_no', 'Payslip No.', 'A', 'text', False, id=True),
        a('pay_month_any_date_in_month', 'Pay month (any date in the month)', 'B', 'date'),
        a('employee', 'Employee', 'C', 'ref', ref={'sheet': 'Auto_Employees', 'col': 'B'}),
        a('employee_id', 'Employee ID', 'D', 'text', False),
        a('basic_salary_override', 'Basic salary (leave blank to use the Employees tab)', 'E', 'money'),
        a('basic_salary_used', 'Basic salary used (₦)', 'F', 'money', False),
        a('allowances', 'Allowances (₦)', 'G', 'money'), a('overtime', 'Overtime (₦)', 'H', 'money'),
        a('bonus', 'Bonus (₦)', 'I', 'money'), a('bonus_reason', 'Bonus reason', 'J', 'text'),
        a('gross_pay', 'Gross pay (₦)', 'K', 'money', False),
        a('paye_tax', 'PAYE tax (₦)', 'L', 'money'), a('employee_pension', 'Employee pension (8%) (₦)', 'M', 'money'),
        a('other_deductions', 'Other deductions (₦)', 'N', 'money'),
        a('net_pay', 'Net pay (₦)', 'O', 'money', False),
        a('status', 'Status', 'P', 'select', options=['Draft', 'Approved', 'Paid']),
        a('date_paid', 'Date paid', 'Q', 'date'), a('payment_method', 'Payment method', 'R', 'select', options=PAY_METHODS),
        a('reference', 'Reference', 'S', 'text'), a('notes', 'Notes', 'T', 'text')]},
]
_by = {sh['name']: sh for sh in sheets}

# Payments the business makes get a voucher number, so a payment voucher can be printed and sent
VOUCHERS = {'Auto_Supplier_Payments': 'PS-', 'Auto_Client_Payments': 'PC-'}
for name, pre in VOUCHERS.items():
    sh = _by[name]
    sh['columns'].insert(0, a('voucher_no', 'Voucher No.', 'Z', 'text', False, id=True))
    sh['prefix'] = pre; sh['digits'] = 4
    sh['trigger'] = next(c['key'] for c in sh['columns'] if c['input'])

# Company-level tabs from "Empire International Accounts 2026" (Other Entries, VAT paid to NRS, cash
# balances on the Position tab). They have no rows to import: the accounts workbook's example row is skipped.
def c(key, label, col, typ, inp=True, **kw):
    d = {'key': key, 'label': label, 'col': col, 'input': inp, 'type': typ}
    d.update(kw); return d
YN = ['Yes', 'No']
sheets += [
    {'name': 'Company_Entries', 'title': 'Other entries (company level)', 'book': 'company', 'prefix': 'OE-', 'digits': 4,
     'trigger': 'amount_excl_vat', 'columns': [
        c('entry_no', 'Entry No.', 'A', 'text', False, id=True), c('date', 'Date', 'B', 'date'),
        c('type', 'Type', 'C', 'select', options=['Income', 'Expense']),
        c('category', 'Category', 'D', 'select', options=['Audit & Accounting', 'Legal & Filing', 'Bank Charges', 'Rent', 'Utilities',
                                                          'Insurance', 'Directors', 'Interest Received', 'Other Income', 'Other Expense']),
        c('description', 'Description', 'E', 'text'), c('amount_excl_vat', 'Amount excl. VAT (₦)', 'F', 'money'),
        c('vat_applies', 'VAT applies? (Yes/No)', 'G', 'yesno', options=YN), c('vat', 'VAT (₦)', 'H', 'money', False),
        c('total_incl_vat', 'Total incl. VAT (₦)', 'I', 'money', False),
        c('paid_received_via', 'Paid / Received via', 'J', 'select', options=['Bank Transfer', 'Cash', 'POS', 'Cheque']),
        c('reference', 'Reference', 'K', 'text')]},
    {'name': 'Company_VAT_Payments', 'title': 'VAT paid to NRS', 'book': 'company', 'prefix': 'VP-', 'digits': 4,
     'trigger': 'amount_paid', 'columns': [
        c('payment_no', 'Payment No.', 'A', 'text', False, id=True),
        c('vat_month', 'VAT month (any date in the month)', 'B', 'date'), c('amount_paid', 'VAT Paid to NRS (₦)', 'C', 'money'),
        c('date_paid', 'Date Paid', 'D', 'date'), c('receipt_ref', 'Receipt / Ref', 'E', 'text'), c('notes', 'Notes', 'F', 'text')]},
    {'name': 'Company_Tax_Payments', 'title': 'Company income tax paid to NRS', 'book': 'company', 'prefix': 'CT-', 'digits': 4,
     'trigger': 'amount_paid', 'columns': [
        c('payment_no', 'Payment No.', 'A', 'text', False, id=True),
        c('tax_year', 'Tax year (year of the profits)', 'B', 'text'), c('amount_paid', 'CIT paid to NRS (₦)', 'C', 'money'),
        c('date_paid', 'Date Paid', 'D', 'date'), c('receipt_ref', 'NRS receipt / Ref', 'E', 'text'), c('notes', 'Notes', 'F', 'text')]},
    {'name': 'Company_Fixed_Assets', 'title': 'Fixed assets', 'book': 'company', 'prefix': 'FA-', 'digits': 4,
     'trigger': 'cost', 'columns': [
        c('asset_no', 'Asset No.', 'A', 'text', False, id=True), c('date_acquired', 'Date acquired', 'B', 'date'),
        c('description', 'Description', 'C', 'text'),
        c('business', 'Business', 'D', 'select', options=['Green Energy', 'Automobile', 'Company Level']),
        c('cost', 'Cost (₦)', 'E', 'money'), c('date_disposed', 'Date sold / written off (blank if still owned)', 'F', 'date'),
        c('notes', 'Notes', 'G', 'text')]},
    {'name': 'Company_Cash', 'title': 'Cash balances', 'book': 'company', 'prefix': 'CB-', 'digits': 4,
     'trigger': 'amount', 'columns': [
        c('entry_no', 'Entry No.', 'A', 'text', False, id=True), c('date', 'Date', 'B', 'date'),
        c('business', 'Business', 'C', 'select', options=['Green Energy', 'Automobile', 'Company Level']),
        c('kind', 'Balance', 'D', 'select', options=['Cash at bank', 'Cash in hand']),
        c('amount', 'Amount (₦)', 'E', 'money'), c('notes', 'Notes', 'F', 'text')]},
]

settings = {
    'autoFxRate': st['C4'].value,
    'autoVatRate': st['C6'].value,
    'autoCompanyName': st['I5'].value or st['C5'].value,
    'autoRcNumber': st['I6'].value,
    'autoAddress': st['I7'].value,
    'autoPhone': str(st['I8'].value),
    'autoEmail': 'empireinvestmentsinternational@gmail.com',  # Automobile contact email (owner's instruction 2026-12-11)
    'autoBankName': st['I10'].value,
    'autoAccountName': st['I11'].value,
    'autoAccountNumber': str(st['I12'].value),
    'autoQuoteValidDays': st['I13'].value,
    'autoInvoiceTermsDays': st['I14'].value,
    'autoStartMonth': '2026-01-01',
    # Company income tax (Nigeria Tax Act 2025): small companies 0%, others 30%
    'citLargeRate': 0.30,
    'citSmallRate': 0,
    'citTurnoverLimit': 100000000,
    'citFixedAssetsLimit': 250000000,
}
# Automobile staff (department AUTOMOBILE): every Automobile tab except the company's own bank loans,
# which stay with admins, plus Feedback (read-only) to see what buyers, clients and operators said.
# Payroll stays with admins too; staff may see the Employees tab (without pay or bank details) but not change it.
AUTO_STAFF_HIDDEN = {'Auto_Loans', 'Auto_Repayments', 'Auto_Payroll'}
AUTO_STAFF_READ_ONLY = {'Auto_Employees'}
auto_tabs = [s['name'] for s in sheets if s.get('book') == 'auto' and s['name'] not in AUTO_STAFF_HIDDEN]
departments = {'AUTOMOBILE': {'label': 'Automobile', 'edit': [t for t in auto_tabs if t not in AUTO_STAFF_READ_ONLY],
                              'view': auto_tabs + ['Feedback']}}
schema = {'version': 1, 'settings': settings, 'departments': departments, 'sheets': sheets}


def val(v):
    if isinstance(v, datetime.datetime): return v.date().isoformat()
    if isinstance(v, datetime.date): return v.isoformat()
    if isinstance(v, float) and v == int(v): return int(v)
    if isinstance(v, str): return v.strip()
    return v


seed = {}
for (wname, aname, _), sh in zip(TABS, sheets):
    wv = wbv[wname]; wf = wbf[wname]; recs = []
    inputs = [c for c in sh['columns'] if c['input']]
    for r in range(5, wv.max_row + 1):
        if all(wv.cell(r, column_index_from_string(c['col'])).value in (None, '') for c in inputs): continue
        data = {}
        for c in sh['columns']:
            ci = column_index_from_string(c['col'])
            v = wv.cell(r, ci).value
            if v in (None, ''): continue
            fv = wf.cell(r, ci).value
            isf = isinstance(fv, str) and fv.startswith('=')
            if (not isf) or c.get('id'): data[c['key']] = val(v)
        data['_row'] = r - 4; recs.append(data)
    seed[aname] = recs

for name, pre in VOUCHERS.items():
    for r in seed[name]: r['voucher_no'] = f"{pre}{r['_row']:04d}"


def parties(name, idpre, key, rows):
    out, seen = [], set()
    for row in rows:
        nm = str(row.get(key[0]) or '').strip()
        if not nm or nm.lower() in seen: continue
        seen.add(nm.lower())
        rec = {k2: row[k1] for k1, k2 in key[1:] if row.get(k1) not in (None, '')}
        rec[PARTY_NAME[name]] = nm
        n = len(out) + 1
        rec[PARTY_ID[name]] = f'{idpre}{n:04d}'; rec['_row'] = n
        out.append(rec)
    seed[name] = out


PARTY_NAME = {'Auto_Customers': 'full_name', 'Auto_Vendors': 'vendor_name', 'Auto_Clients': 'client_name', 'Auto_Suppliers': 'supplier_name'}
PARTY_ID = {'Auto_Customers': 'customer_id', 'Auto_Vendors': 'vendor_id', 'Auto_Clients': 'client_id', 'Auto_Suppliers': 'supplier_id'}
parties('Auto_Customers', 'CUS-', ('buyer_name', ('buyer_phone', 'phone')), seed['Auto_Sales'] + [
    {'buyer_name': q.get('customer_name'), 'buyer_phone': q.get('phone')} for q in seed['Auto_Quotations']] + [
    {'buyer_name': i.get('bill_to'), 'buyer_phone': i.get('phone')} for i in seed['Auto_Invoices'] if i.get('type') != 'Fleet Monthly'])
parties('Auto_Vendors', 'VEN-', ('vendor_fleet_operator',), seed['Auto_Fleet_Cars'])
parties('Auto_Clients', 'CLI-', ('client_car_owner', ('client_phone', 'phone')), seed['Auto_Fleet_Cars'])
parties('Auto_Suppliers', 'SUP-', ('supplier_name', ('supplier_type', 'supplier_type')), seed['Auto_Supplier_Payments'])

os.makedirs(args.out, exist_ok=True)
json.dump(schema, open(os.path.join(args.out, 'auto-schema.json'), 'w', encoding='utf8'), indent=1, ensure_ascii=False)
json.dump(seed, open(os.path.join(args.out, 'auto-seed.json'), 'w', encoding='utf8'), indent=1, ensure_ascii=False)
for k, v in seed.items(): print(k, len(v))
