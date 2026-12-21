"""Legal, HR and Compliance department for the staff app.

Writes backend/src/main/resources/ops/legal-schema.json (tabs, department access, settings) and
legal-seed.json (a starter Compliance register of Nigerian obligations). Run from the repo root:

    python tools/legal_hr_schema.py

The obligations reflect Nigerian law as generally applied to a private limited company in Abuja
(Nigeria Tax Act 2025 / NRS, Pension Reform Act 2014, Employees' Compensation Act 2010, ITF Act 2011,
Labour Act, NDPA 2023 and the GAID 2025, CAMA 2020, NEMSA and SON rules). Dates are starting points:
the department confirms each one with the company's lawyer, accountant or tax adviser.
"""
import json
import pathlib

OUT = pathlib.Path(__file__).resolve().parent.parent / 'backend' / 'src' / 'main' / 'resources' / 'ops'

YN = ['Yes', 'No']
BIZ = ['Whole company', 'Green Energy', 'Automobile']


def c(key, label, col, typ, inp=True, **kw):
    d = {'key': key, 'label': label, 'col': col, 'input': inp, 'type': typ}
    d.update(kw)
    return d


EMP = {'sheet': 'Employees', 'col': 'B'}

sheets = [
    {'name': 'Compliance_Register', 'title': 'Compliance register', 'prefix': 'CMP-', 'digits': 4, 'trigger': 'obligation',
     'columns': [
         c('obligation_id', 'Obligation ID', 'A', 'text', False, id=True),
         c('obligation', 'Obligation', 'B', 'text'),
         c('area', 'Area', 'C', 'select', options=['Tax', 'Pension and social insurance', 'Employment', 'Data protection',
                                                   'Corporate (CAC)', 'Licences and permits', 'Insurance', 'Health and safety',
                                                   'Industry standards']),
         c('regulator', 'Regulator / body', 'D', 'text'),
         c('applies_to', 'Applies to', 'E', 'select', options=BIZ),
         c('frequency', 'How often', 'F', 'select', options=['Monthly', 'Quarterly', 'Every 6 months', 'Yearly',
                                                             'Every 2 years', 'Each time it happens', 'Once']),
         c('due_rule', 'When it is due', 'G', 'text'),
         c('next_due', 'Next due date', 'H', 'date'),
         c('last_done', 'Last done on', 'I', 'date'),
         c('responsible', 'Responsible person', 'J', 'text'),
         c('evidence_ref', 'Evidence / receipt ref', 'K', 'text'),
         c('notes', 'Notes', 'L', 'text'),
         c('days_left', 'Days left', 'M', 'number', False),
         c('status', 'Status', 'N', 'text', False),
     ]},
    {'name': 'Legal_Contracts', 'title': 'Contracts register', 'prefix': 'CON-', 'digits': 4, 'trigger': 'title',
     'columns': [
         c('contract_no', 'Contract No.', 'A', 'text', False, id=True),
         c('title', 'Contract title', 'B', 'text'),
         c('party', 'Other party', 'C', 'text'),
         c('contract_type', 'Type', 'D', 'select', options=[
             'Supply, Installation, Finance and Access Agreement', 'Technician MOU', 'Supplier agreement', 'Employment contract',
             'Fleet management agreement', 'Vehicle sale agreement', 'Loan agreement', 'Lease / tenancy', 'NDA', 'Other']),
         c('business', 'Business', 'E', 'select', options=BIZ),
         c('start_date', 'Start date', 'F', 'date'),
         c('end_date', 'End date (blank if open-ended)', 'G', 'date'),
         c('value', 'Contract value (₦)', 'H', 'money'),
         c('signed_by_both', 'Signed by both sides? (Yes/No)', 'I', 'yesno', options=YN),
         c('stamp_duty_paid', 'Stamp duty paid? (Yes/No)', 'J', 'yesno', options=YN),
         c('where_kept', 'Where the signed copy is kept', 'K', 'text'),
         c('renewal_notice_days', 'Notice needed before end (days)', 'L', 'number'),
         c('responsible', 'Responsible person', 'M', 'text'),
         c('notes', 'Notes', 'N', 'text'),
         c('days_to_end', 'Days to end', 'O', 'number', False),
         c('status', 'Status', 'P', 'text', False),
     ]},
    {'name': 'Legal_Matters', 'title': 'Legal matters and disputes', 'prefix': 'LM-', 'digits': 4, 'trigger': 'title',
     'columns': [
         c('matter_no', 'Matter No.', 'A', 'text', False, id=True),
         c('opened_date', 'Date opened', 'B', 'date'),
         c('title', 'Matter', 'C', 'text'),
         c('matter_type', 'Type', 'D', 'select', options=['Debt recovery', 'Customer dispute', 'Supplier dispute',
                                                          'Employment dispute', 'Regulatory / tax', 'Property', 'Other']),
         c('other_party', 'Other party', 'E', 'text'),
         c('business', 'Business', 'F', 'select', options=BIZ),
         c('lawyer', 'Lawyer / firm', 'G', 'text'),
         c('forum', 'Court / forum', 'H', 'text'),
         c('amount_claimed', 'Amount claimed (₦)', 'I', 'money'),
         c('next_date', 'Next hearing / deadline', 'J', 'date'),
         c('next_step', 'Next step', 'K', 'text'),
         c('matter_status', 'Matter status', 'L', 'select', options=['Open', 'Awaiting court date', 'Settled', 'Won', 'Lost', 'Closed']),
         c('legal_costs', 'Legal costs to date (₦)', 'M', 'money'),
         c('notes', 'Notes', 'N', 'text'),
         c('days_open', 'Days open', 'O', 'number', False),
         c('alert', 'Alert', 'P', 'text', False),
     ]},
    {'name': 'HR_Leave', 'title': 'Leave', 'prefix': 'LV-', 'digits': 4, 'trigger': 'employee',
     'columns': [
         c('leave_no', 'Leave No.', 'A', 'text', False, id=True),
         c('employee', 'Employee', 'B', 'ref', ref=EMP),
         c('leave_type', 'Leave type', 'C', 'select', options=['Annual leave', 'Sick leave', 'Maternity leave', 'Paternity leave',
                                                              'Compassionate leave', 'Study leave', 'Unpaid leave']),
         c('start_date', 'First day of leave', 'D', 'date'),
         c('end_date', 'Last day of leave', 'E', 'date'),
         c('leave_status', 'Leave status', 'F', 'select', options=['Requested', 'Approved', 'Declined', 'Taken', 'Cancelled']),
         c('approved_by', 'Approved by', 'G', 'text'),
         c('medical_certificate', 'Medical certificate (sick leave)? (Yes/No)', 'H', 'yesno', options=YN),
         c('notes', 'Notes', 'I', 'text'),
         c('working_days', 'Working days', 'J', 'number', False),
         c('entitlement', 'Yearly entitlement (days)', 'K', 'number', False),
         c('used_this_year', 'Used this year incl. this (days)', 'L', 'number', False),
         c('balance', 'Days left this year', 'M', 'number', False),
         c('check', 'Check', 'N', 'text', False),
     ]},
    {'name': 'HR_Discipline', 'title': 'Discipline and grievances', 'prefix': 'DSC-', 'digits': 4, 'trigger': 'employee',
     'columns': [
         c('case_no', 'Case No.', 'A', 'text', False, id=True),
         c('employee', 'Employee', 'B', 'ref', ref=EMP),
         c('date_reported', 'Date reported', 'C', 'date'),
         c('case_type', 'Type', 'D', 'select', options=['Disciplinary', 'Grievance (raised by employee)']),
         c('issue', 'Issue', 'E', 'select', options=['Lateness / absence', 'Misconduct', 'Poor performance', 'Theft / fraud',
                                                     'Harassment', 'Safety breach', 'Pay / working conditions', 'Other']),
         c('details', 'Details', 'F', 'text'),
         c('query_date', 'Query issued on', 'G', 'date'),
         c('response_received', 'Written response received? (Yes/No)', 'H', 'yesno', options=YN),
         c('hearing_date', 'Hearing date', 'I', 'date'),
         c('outcome', 'Outcome', 'J', 'select', options=['No action', 'Verbal warning', 'Written warning', 'Final warning',
                                                         'Suspension', 'Termination', 'Dismissal', 'Grievance resolved']),
         c('outcome_date', 'Outcome date', 'K', 'date'),
         c('appeal', 'Appealed? (Yes/No)', 'L', 'yesno', options=YN),
         c('notes', 'Notes', 'M', 'text'),
         c('status', 'Status', 'N', 'text', False),
     ]},
    {'name': 'HR_Training', 'title': 'Training and certificates', 'prefix': 'TRN-', 'digits': 4, 'trigger': 'course',
     'columns': [
         c('record_no', 'Record No.', 'A', 'text', False, id=True),
         c('employee', 'Employee / technician', 'B', 'text'),
         c('course', 'Course / certificate', 'C', 'text'),
         c('category', 'Category', 'D', 'select', options=['NEMSA electrical certification', 'Health and safety', 'Working at height',
                                                           'COREN / professional body', 'Product training', 'Driving / vehicle',
                                                           'Data protection', 'Induction', 'Other']),
         c('provider', 'Provider', 'E', 'text'),
         c('date_completed', 'Date completed', 'F', 'date'),
         c('certificate_no', 'Certificate No.', 'G', 'text'),
         c('expiry_date', 'Expiry date (blank if none)', 'H', 'date'),
         c('cost', 'Cost (₦)', 'I', 'money'),
         c('notes', 'Notes', 'J', 'text'),
         c('status', 'Status', 'K', 'text', False),
     ]},
    {'name': 'HSE_Incidents', 'title': 'Health and safety incidents', 'prefix': 'INC-', 'digits': 4, 'trigger': 'description',
     'columns': [
         c('incident_no', 'Incident No.', 'A', 'text', False, id=True),
         c('date', 'Date of incident', 'B', 'date'),
         c('location', 'Location / site', 'C', 'text'),
         c('work_order', 'Work order (if at a job)', 'D', 'ref', ref={'sheet': 'Work_Orders', 'col': 'A'}),
         c('business', 'Business', 'E', 'select', options=BIZ),
         c('incident_type', 'Type', 'F', 'select', options=['Injury', 'Near miss', 'Electrical fault / fire', 'Vehicle accident',
                                                            'Property damage', 'Theft', 'Other']),
         c('person_involved', 'Person involved', 'G', 'text'),
         c('description', 'What happened', 'H', 'text'),
         c('injury', 'Anyone injured? (Yes/No)', 'I', 'yesno', options=YN),
         c('days_off_work', 'Days off work', 'J', 'number'),
         c('reported_to_nsitf', 'Reported to NSITF? (Yes/No)', 'K', 'yesno', options=YN),
         c('reported_date', 'Date reported to NSITF', 'L', 'date'),
         c('corrective_action', 'Corrective action', 'M', 'text'),
         c('incident_status', 'Incident status', 'N', 'select', options=['Open', 'Action taken', 'Closed']),
         c('alert', 'Alert', 'O', 'text', False),
     ]},
    {'name': 'Data_Protection_Log', 'title': 'Data protection log', 'prefix': 'DPL-', 'digits': 4, 'trigger': 'log_type',
     'columns': [
         c('log_no', 'Log No.', 'A', 'text', False, id=True),
         c('date_received', 'Date received / found', 'B', 'date'),
         c('log_type', 'Type', 'C', 'select', options=['Access request', 'Correction request', 'Deletion request',
                                                       'Objection / consent withdrawn', 'Complaint', 'Data breach']),
         c('person_or_system', 'Person / system concerned', 'D', 'text'),
         c('details', 'Details', 'E', 'text'),
         c('action_taken', 'Action taken', 'F', 'text'),
         c('reported_to_ndpc', 'Breach reported to NDPC? (Yes/No)', 'G', 'yesno', options=YN),
         c('date_closed', 'Date closed', 'H', 'date'),
         c('response_due', 'Response due by', 'I', 'date', False),
         c('status', 'Status', 'J', 'text', False),
     ]},
]

CARDS = {'Compliance_Register': ['area', 'next_due', 'days_left', 'responsible'], 'Legal_Contracts': ['party', 'contract_type', 'end_date', 'value'], 'Legal_Matters': ['matter_status', 'other_party', 'next_date', 'alert'], 'HR_Leave': ['leave_type', 'start_date', 'working_days', 'balance'], 'HR_Discipline': ['issue', 'date_reported', 'outcome'], 'HR_Training': ['employee', 'category', 'expiry_date'], 'HSE_Incidents': ['date', 'incident_type', 'incident_status', 'alert'], 'Data_Protection_Log': ['person_or_system', 'date_received', 'response_due']}
for _s in sheets:
    _s['cards'] = CARDS[_s['name']]

department = {
    'label': 'Legal, HR and Compliance',
    'edit': ['Compliance_Register', 'Legal_Contracts', 'Legal_Matters', 'HR_Leave', 'HR_Discipline', 'HR_Training',
             'HSE_Incidents', 'Data_Protection_Log', 'Employees', 'Auto_Employees'],
    'view': ['Compliance_Register', 'Legal_Contracts', 'Legal_Matters', 'HR_Leave', 'HR_Discipline', 'HR_Training',
             'HSE_Incidents', 'Data_Protection_Log', 'Employees', 'Auto_Employees', 'Customers', 'Sales', 'Work_Orders', 'Technicians',
             'Suppliers', 'Feedback'],
}

settings = {
    'hrAnnualLeaveDays': 6,        # Labour Act s18: at least 6 working days after 12 months' service
    'hrSickLeaveDays': 12,         # Labour Act s16: up to 12 working days' paid sick leave a year
    'hrMaternityLeaveDays': 60,    # Labour Act s54: 12 weeks (about 60 working days)
    'hrPaternityLeaveDays': 14,    # company policy (no Labour Act minimum)
    'complianceWarnDays': 30,
    'dataRequestDays': 30,         # reply to data subject requests within 30 days (NDPA / GAID)
    'dataBreachHours': 72,         # notify NDPC of a qualifying breach within 72 hours (NDPA s40)
}

# Starter compliance register: (obligation, area, regulator, applies_to, frequency, due_rule, next_due, notes)
O = [
    ('VAT return and payment', 'Tax', 'Nigeria Revenue Service (NRS)', 'Whole company', 'Monthly',
     'By the 21st of the following month', '2026-12-21', 'One return for the whole company; see Company Performance, VAT.'),
    ('Withholding tax remittance and schedule', 'Tax', 'Nigeria Revenue Service (NRS)', 'Whole company', 'Monthly',
     'By the 21st of the following month', '2026-12-21', 'On qualifying supplier and contractor payments.'),
    ('PAYE remittance (staff income tax)', 'Tax', 'FCT Internal Revenue Service', 'Whole company', 'Monthly',
     'By the 10th of the following month', '2027-01-10', 'From Payroll: PAYE deducted from each payslip.'),
    ('Annual PAYE return (Form H1)', 'Tax', 'FCT Internal Revenue Service', 'Whole company', 'Yearly',
     'By 31 January for the previous year', '2027-01-31', ''),
    ('Company income tax return and payment', 'Tax', 'Nigeria Revenue Service (NRS)', 'Whole company', 'Yearly',
     'Within 6 months of the financial year end', '2027-06-30', 'See Company Performance, Company income tax (0% small / 30% large).'),
    ('Tax clearance certificate', 'Tax', 'Nigeria Revenue Service (NRS)', 'Whole company', 'Yearly',
     'Renew each year (needed for contracts and permits)', '2027-03-31', ''),
    ('Pension contributions to each staff member\'s PFA', 'Pension and social insurance', 'PenCom', 'Whole company', 'Monthly',
     'Within 7 working days of paying salaries', '2027-01-09',
     'Employer at least 10%, employee at least 8% of monthly basic + housing + transport (Pension Reform Act 2014), for 3 or more staff.'),
    ('Group life insurance for staff', 'Insurance', 'PenCom / NAICOM-licensed insurer', 'Whole company', 'Yearly',
     'Renew before the policy ends', '2027-01-31', 'At least 3 times each employee\'s annual total emoluments (Pension Reform Act 2014 s4(5)).'),
    ('Employees\' Compensation Scheme contribution', 'Pension and social insurance', 'NSITF', 'Whole company', 'Monthly',
     '1% of total monthly payroll', '2027-01-31', 'Employees\' Compensation Act 2010. Report workplace injuries to NSITF within 7 days (Incidents tab).'),
    ('ITF training contribution', 'Pension and social insurance', 'Industrial Training Fund (ITF)', 'Whole company', 'Yearly',
     'By 1 April: 1% of the previous year\'s payroll', '2027-04-01', 'Applies with 5 or more staff, or turnover of ₦50 million or more (ITF Act 2011).'),
    ('National Housing Fund deductions', 'Pension and social insurance', 'Federal Mortgage Bank of Nigeria', 'Whole company', 'Monthly',
     '2.5% of basic salary for eligible staff', '2027-01-31', 'Confirm with your adviser whether and how it applies to your staff.'),
    ('CAC annual return', 'Corporate (CAC)', 'Corporate Affairs Commission', 'Whole company', 'Yearly',
     'Each year, from the anniversary of incorporation', '2027-06-30', 'Confirm the exact date with the company secretary (CAMA 2020).'),
    ('Update CAC on changes (directors, shares, address, PSC)', 'Corporate (CAC)', 'Corporate Affairs Commission', 'Whole company',
     'Each time it happens', 'Within the period CAMA sets after the change', '', ''),
    ('Statutory registers and minutes kept up to date', 'Corporate (CAC)', 'Company secretary', 'Whole company', 'Yearly',
     'Review each year', '2027-06-30', 'Register of members, directors, persons with significant control; board minutes.'),
    ('Annual financial statements (and audit if required)', 'Corporate (CAC)', 'CAC / NRS', 'Whole company', 'Yearly',
     'Prepared after the year end; filed with CAC and NRS', '2027-06-30', 'Small companies may be exempt from audit under CAMA 2020: confirm.'),
    ('Data Protection Compliance Audit Return', 'Data protection', 'Nigeria Data Protection Commission (NDPC)', 'Whole company', 'Yearly',
     'By 31 March each year', '2027-03-31', 'If the company is a data controller of major importance (NDPA 2023 / GAID 2025).'),
    ('Registration with NDPC as data controller', 'Data protection', 'Nigeria Data Protection Commission (NDPC)', 'Whole company', 'Once',
     'Check whether registration is required and register', '2027-01-31', ''),
    ('Data Protection Officer appointed', 'Data protection', 'Nigeria Data Protection Commission (NDPC)', 'Whole company', 'Once',
     'Appoint and record the name', '2027-01-31', 'NDPA 2023 s32 (data controllers of major importance).'),
    ('Privacy notice on the website and customer app', 'Data protection', 'Nigeria Data Protection Commission (NDPC)', 'Whole company', 'Yearly',
     'Review each year', '2027-01-31', 'Customer reviews appear on the website only with the customer\'s consent.'),
    ('Report qualifying data breaches to NDPC', 'Data protection', 'Nigeria Data Protection Commission (NDPC)', 'Whole company',
     'Each time it happens', 'Within 72 hours of becoming aware', '', 'Log every breach in the Data protection log.'),
    ('Written employment contracts for new staff', 'Employment', 'Federal Ministry of Labour', 'Whole company', 'Each time it happens',
     'Within 3 months of starting (Labour Act s7)', '', 'Record each one in the Contracts register.'),
    ('Staff handbook / HR policies reviewed', 'Employment', 'Company', 'Whole company', 'Yearly',
     'Review each year', '2027-06-30', 'Leave, discipline and grievance, health and safety, anti-harassment, data protection.'),
    ('NEMSA certification for electrical installers', 'Industry standards', 'NEMSA', 'Green Energy', 'Yearly',
     'Keep each installer\'s certificate valid', '2027-03-31', 'Track each certificate in Training and certificates.'),
    ('SON conformity (SONCAP) for imported panels, inverters and batteries', 'Industry standards', 'Standards Organisation of Nigeria (SON)',
     'Green Energy', 'Each time it happens', 'For each import shipment', '', 'Keep the certificate with the purchase order.'),
    ('Business premises and signage permits', 'Licences and permits', 'FCT / Area Council', 'Whole company', 'Yearly',
     'Renew each year', '2027-03-31', ''),
    ('Company vehicle insurance (third party at least)', 'Insurance', 'NAICOM-licensed insurer', 'Automobile', 'Yearly',
     'Renew before the policy ends', '2027-03-31', 'Compulsory third-party motor insurance (Insurance Act).'),
    ('Vehicle papers for cars in stock and fleet', 'Licences and permits', 'Nigeria Customs Service / FRSC / State MVA', 'Automobile',
     'Each time it happens', 'For each car: customs papers, licence, roadworthiness', '', 'See Automobile, Vehicles.'),
    ('Premises fire insurance and fire safety', 'Insurance', 'NAICOM-licensed insurer / Fire Service', 'Whole company', 'Yearly',
     'Renew before the policy ends', '2027-03-31', ''),
    ('Workplace health and safety review', 'Health and safety', 'Federal Ministry of Labour (Factories Act)', 'Whole company', 'Yearly',
     'Review each year', '2027-06-30', 'PPE, working at height, electrical safety, first aid.'),
]
seed = {'Compliance_Register': [
    {'obligation_id': f'CMP-{i:04d}', 'obligation': o, 'area': a, 'regulator': r, 'applies_to': biz, 'frequency': f,
     'due_rule': rule, **({'next_due': due} if due else {}), **({'notes': n} if n else {}), '_row': i}
    for i, (o, a, r, biz, f, rule, due, n) in enumerate(O, start=1)]}

(OUT / 'legal-schema.json').write_text(json.dumps(
    {'version': 1, 'settings': settings, 'departments': {'LEGAL_HR': department}, 'sheets': sheets},
    ensure_ascii=False, indent=1), encoding='utf-8')
(OUT / 'legal-seed.json').write_text(json.dumps(seed, ensure_ascii=False, indent=1), encoding='utf-8')
print('legal-schema.json:', len(sheets), 'tabs;', 'legal-seed.json:', len(O), 'obligations')
