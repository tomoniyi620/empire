"""Rebuild the staff app structure (ops-schema.json) and starting data (ops-seed.json)
from the Empire workbooks. Run from the empire folder:

  pip install openpyxl
  python tools/workbook_to_app.py --master Empire_Operations_Workbook_2026_Actual.xlsx \\
      --sales Empire_Sales.xlsx --finance Empire_Finance.xlsx --operations Empire_Operations_and_Warehouse.xlsx

The app imports ops-seed.json only when its tables are empty (first start).
"""
import openpyxl, re, json, datetime, sys, warnings
from openpyxl.utils import get_column_letter, column_index_from_string
warnings.filterwarnings('ignore')
import argparse, zipfile, os
ap=argparse.ArgumentParser(description='Rebuild the staff app schema and starting data from the Empire workbooks.')
ap.add_argument('--master', required=True, help='Empire_Operations_Workbook_2026_Actual.xlsx')
ap.add_argument('--sales', required=True, help='Empire_Sales.xlsx')
ap.add_argument('--finance', required=True, help='Empire_Finance.xlsx')
ap.add_argument('--operations', required=True, help='Empire_Operations_and_Warehouse.xlsx')
ap.add_argument('--out', default='backend/src/main/resources/ops', help='output folder')
args=ap.parse_args()
MASTER=args.master
DEPTS={'SALES':args.sales,'FINANCE':args.finance,'OPERATIONS':args.operations}
import os
os.makedirs(args.out, exist_ok=True)
SCHEMA_OUT=os.path.join(args.out,'ops-schema.json'); SEED_OUT=os.path.join(args.out,'ops-seed.json')
DEPT_LABEL={'SALES':'Sales','FINANCE':'Finance','OPERATIONS':'Operations and warehouse'}
wbf=openpyxl.load_workbook(MASTER)
wbv=openpyxl.load_workbook(MASTER,data_only=True)

# --- validations from raw xml (extracted earlier)
def read_validations(path):
    out=[]
    with zipfile.ZipFile(path) as z:
        wbx=z.read('xl/workbook.xml').decode('utf8'); rels=z.read('xl/_rels/workbook.xml.rels').decode('utf8')
        sheets=re.findall(r'<sheet [^>]*name="([^"]+)"[^>]*r:id="([^"]+)"',wbx)
        rmap=dict(re.findall(r'Id="([^"]+)"[^>]*Target="([^"]+)"',rels))
        for name,rid in sheets:
            p='xl/'+rmap[rid].lstrip('/').replace('xl/','')
            x=z.read(p).decode('utf8')
            for m in re.finditer(r'<x14:dataValidation[^>]*>(.*?)</x14:dataValidation>',x,re.S):
                f=re.search(r'<xm:f>(.*?)</xm:f>',m.group(1)); sq=re.search(r'<xm:sqref>(.*?)</xm:sqref>',m.group(1))
                if f and sq: out.append((name.replace('&amp;','&'),sq.group(1),f.group(1)))
    return out
xmlval={}
for s,sq,f in read_validations(MASTER):
    for rng in sq.split():
        c1=re.match(r'([A-Z]+)',rng).group(1); c2=re.match(r'.*:([A-Z]+)',rng)
        c2=c2.group(1) if c2 else c1
        for ci in range(column_index_from_string(c1),column_index_from_string(c2)+1):
            xmlval[(s,get_column_letter(ci))]=f

# Lists
lw=wbv['Lists']
lists={}
for ci in range(1,lw.max_column+1):
    vals=[lw.cell(r,ci).value for r in range(5,40)]
    vals=[v for v in vals if v not in (None,'')]
    lists[get_column_letter(ci)]=[str(v) if not isinstance(v,float) else str(int(v)) for v in vals]

def slug(h):
    h=h.replace('â‚¦','').replace('₦','')
    s=re.sub(r'[^a-zA-Z0-9]+','_',h).strip('_').lower()
    return s or 'col'

PREFIX_RE=re.compile(r'=IF\(([A-Z]+)5="","","([A-Z]+-)"&TEXT\(ROW\(\)-4,"(0+)"\)\)')
SHEETS=['Leads','Customers','Quotations','Quotation_Lines','Sales','Marketers','Extended_Warranty',
 'Invoices','Invoice_Lines','Payments','PDC_Register','Referral_Payments','Expenses','Misc_Costs',
 'Purchase_Orders','PO_Lines','Work_Orders','WO_Lines','Inventory','Stock_Movements','Maintenance',
 'Warranty_Claims','Suppliers','Technicians','Items','Package_BOM','Employees','Payroll','Loans','Loan_Payments']
TITLES={'Loans':'Company loans','Loan_Payments':'Loan repayments','PDC_Register':'Post-dated cheques','PO_Lines':'PO lines','WO_Lines':'Work order lines','Package_BOM':'Package bill of materials','Misc_Costs':'Misc costs'}
sheets=[]; colmaps={}
for s in SHEETS:
    wf=wbf[s]; wv=wbv[s]
    hr=4; cols=[]; seen={}
    prefix=None;digits=4;trigger=None
    for c in wf[5]:
        h=wf.cell(hr,c.column).value
        if h is None: continue
        h=str(h).replace('â‚¦','₦')
        L=get_column_letter(c.column)
        isf=isinstance(c.value,str) and c.value.startswith('=')
        k=slug(h)
        if k in seen: seen[k]+=1; k=f'{k}_{seen[k]}'
        else: seen[k]=1
        nf=c.number_format or ''
        if '₦' in h: t='money'
        elif '%' in nf or h.endswith('%') or '%' in h and 'override' in h.lower(): t='percent'
        elif re.search(r'[dy]{1,4}',nf.lower()) and not re.search(r'0',nf) : t='date'
        else: t='text'
        if t=='text' and re.search(r'\b(qty|days|years|months|rating|instalment no|term|year \()',h.lower()): t='number'
        col={'key':k,'label':h,'col':L,'input':not isf}
        m=PREFIX_RE.match(str(c.value)) if isf else None
        if m and prefix is None:
            prefix=m.group(2);digits=len(m.group(3));trigger=m.group(1)
            col['id']=True
        f=xmlval.get((s,L))
        if f:
            m2=re.match(r"(\w+)!\$([A-Z]+)\$\d+:\$[A-Z]+\$\d+",f)
            if m2:
                if m2.group(1)=='Lists':
                    col['options']=lists.get(m2.group(2),[]); t='select'
                    if col['options']==['Yes','No'] or col['options']==['Yes', 'No']: t='yesno'
                elif m2.group(1)=='Lead_Report':
                    col['options']=[v for v in [wbv['Lead_Report'].cell(r,1).value for r in range(25,33)] if v]; t='select'
                else:
                    col['ref']={'sheet':m2.group(1),'col':m2.group(2)}; t='ref'
        for dv in wf.data_validations.dataValidation:
            if L+'5' in str(dv.sqref).split(' ')[0] or any(re.match(rf'{L}5:',x) for x in str(dv.sqref).split()):
                if dv.type=='list' and dv.formula1 and dv.formula1.startswith('"'):
                    col['options']=dv.formula1.strip('"').split(','); t='select'
        if '(helper)' in h or h=='Line key': col['hidden']=True
        col['type']=t
        cols.append(col)
    # trigger -> key
    trig=None
    if trigger:
        for c in cols:
            if c['col']==trigger: trig=c['key']
    sh={'name':s,'title':TITLES.get(s,s.replace('_',' ')),'prefix':prefix,'digits':digits,'trigger':trig,'columns':cols}
    if s in ('Items','Package_BOM'): sh['keyCol']=cols[0]['key']
    sheets.append(sh); colmaps[s]=cols

# types fix from actual data values
for sh in sheets:
    wv=wbv[sh['name']]
    for c in sh['columns']:
        ci=column_index_from_string(c['col'])
        for r in range(5,min(wv.max_row,1004)+1):
            v=wv.cell(r,ci).value
            if isinstance(v,(datetime.datetime,datetime.date)): c['type']='date' if c['type'] in('text','number') else c['type']; break

# departments
deps={}
for d,f in DEPTS.items():
    w=openpyxl.load_workbook(f,read_only=True)
    sh=w['Start_Here']; txt=' '.join(str(x) for r in sh.iter_rows(values_only=True) for x in r if x)
    m=re.search(r'TYPE IN THESE TABS \(blue cells only\):(.*?)PRINT AND REPORT',txt)
    edit=[x.strip() for x in re.sub(r'\(.*?\)','',m.group(1)).split(',')]
    edit=sorted([x for x in edit if x in SHEETS],key=SHEETS.index)  # app tab order follows SHEETS
    view=[n for n in w.sheetnames if n in SHEETS]
    deps[d]={'label':DEPT_LABEL[d],'edit':edit,'view':sorted(set(view)|set(edit),key=SHEETS.index)}
    w.close()

# settings
st=wbv['Settings']; settings={}
SKEY={'VAT rate':'vatRate','Markup on cost (cash price)':'markup','Price rounding (nearest ₦)':'priceRounding','Minimum deposit %':'minDeposit','Interest rate per year (reducing balance)':'apr','Standard loan term (months)':'termMonths','Add first-year maintenance fee to the financed amount? (Yes/No)':'maintInLoan','Referral commission %':'referralPct','Late-payment grace period (days)':'graceDays','Supplier deposit % on release':'supplierDepositPct','Supplier credit days for the balance':'supplierCreditDays','Technician fee retention %':'retentionPct','Retention period (days)':'retentionDays','Reporting year':'reportingYear','Warranty "expiring soon" alert (days)':'warrantyAlertDays','Maintenance alert window (days)':'maintAlertDays','Post-dated cheque alert window (days)':'pdcAlertDays','Default after this many instalments behind':'defaultInstalments','Default after this many days past due':'defaultDays','Default charge per day (% of each missed instalment)':'defaultChargePct','Employee referral bonus % (staff who refer a customer)':'employeeReferralPct','VAT return filing day (of the following month)':'vatFilingDay','Company name':'companyName','RC number':'rcNumber','Address':'address','Phone':'phone','Email':'email','Bank name (for invoices)':'bankName','Account name':'accountName','Account number':'accountNumber'}
for r in st.iter_rows(values_only=True):
    if r[0] in SKEY: settings[SKEY[r[0]]]=r[1] if not isinstance(r[1],float) or r[1]!=int(r[1]) or SKEY[r[0]] in('vatRate',) else (r[1])
settings['accountNumber']=str(settings.get('accountNumber'))
# Solarcare extended warranty rates (Warranty_Rates sheet): package rates, benchmark per 1m, year-1 per 1m, rounding
wr=wbv['Warranty_Rates']
settings['ewPackageRates']={wr.cell(r,1).value:{'annual':wr.cell(r,4).value,'prepaid5':wr.cell(r,5).value,'prepaid10':wr.cell(r,6).value}
                            for r in range(5,13) if wr.cell(r,1).value}
settings['ewPrepaidPerMillion']=[wr.cell(r,2).value for r in range(17,27)]
settings['ewAnnualPerMillion']=wr.cell(28,2).value
settings['ewRounding']=wr.cell(29,2).value
# packages
pb=wbv['Package_BOM']
packages=[]
for ci in range(6,14):
    packages.append({'name':pb.cell(4,ci).value,'installCost':pb.cell(49,ci).value,'maintFee':pb.cell(64,ci).value,'dailyUse':pb.cell(61,ci).value,'priceCheck':pb.cell(51,ci).value})

out={'version':1,'settings':settings,'packages':packages,'departments':deps,'sheets':sheets}
# app-specific adjustments
import re as _re
def _slug(h): return _re.sub(r'[^a-zA-Z0-9]+','_',h).strip('_').lower()
for p in packages: p['bomKey']=_slug(p['name'])
for sh in sheets:
    for c in sh['columns']:
        if sh['name']=='Expenses' and c['key'] in ('category_2','this_year'): c['hidden']=True
        if sh['name']=='Employees' and c['key'] in ('monthly_basic_salary','bank_name','account_no','gross_pay_this_year','net_pay_this_year'): c['adminOnly']=True
        if sh['name']=='WO_Lines' and c['key']=='qty_issued': c['input']=False
        if c['key'].startswith('line_key'): c['hidden']=True
        # item costs stay out of Sales' view, as in the Sales workbook (its Items/Package_BOM cost columns are blank)
        if (sh['name'],c['key']) in (('Items','standard_unit_cost'),('Package_BOM','unit_cost')): c['hideFrom']=['SALES']
    if sh['name'] in ('Quotation_Lines','Invoice_Lines','PO_Lines','WO_Lines'):
        sh['parent']={'Quotation_Lines':['Quotations','quote_no'],'Invoice_Lines':['Invoices','invoice_no'],'PO_Lines':['Purchase_Orders','po_no'],'WO_Lines':['Work_Orders','wo_no']}[sh['name']]
# app-only additions (Feedback tab, technician ratings): not in the Excel workbooks, so keep them from the current schema
if os.path.exists(SCHEMA_OUT):
    old=json.load(open(SCHEMA_OUT,encoding='utf-8'))
    names=[x['name'] for x in sheets]
    for i,osh in enumerate(old.get('sheets',[])):
        if osh.get('appOnly') and osh['name'] not in names:
            after=old['sheets'][i-1]['name'] if i else None
            sheets.insert(names.index(after)+1 if after in names else len(sheets), osh); names=[x['name'] for x in sheets]
        elif osh['name'] in names:
            sh=sheets[names.index(osh['name'])]; have={c['key'] for c in sh['columns']}
            sh['columns']+=[c for c in osh['columns'] if c.get('appOnly') and c['key'] not in have]
    order=[x['name'] for x in sheets]
    for d,od in old.get('departments',{}).items():
        if d not in deps: continue
        for k in ('edit','view'):
            extra=[n for n in od.get(k,[]) if n in order and any(x['name']==n and x.get('appOnly') for x in sheets)]
            deps[d][k]=sorted(set(deps[d][k])|set(extra),key=order.index)
json.dump(out,open(SCHEMA_OUT,'w'),indent=1,default=str,ensure_ascii=False)

# --- seed data
def val(v):
    if isinstance(v,datetime.datetime): return v.date().isoformat()
    if isinstance(v,datetime.date): return v.isoformat()
    if isinstance(v,float) and v==int(v): return int(v)
    return v
seed={}
for sh in sheets:
    if sh.get('appOnly') or sh['name'] not in wbv.sheetnames: continue  # app-only tabs (e.g. Feedback) have no Excel rows
    wv=wbv[sh['name']]; wf=wbf[sh['name']]; recs=[]
    trig=sh.get('trigger') or sh['columns'][0]['key']
    tcol=[c for c in sh['columns'] if c['key']==trig][0]['col']
    for r in range(5,wv.max_row+1):
        tv=wv.cell(r,column_index_from_string(tcol)).value
        if tv in (None,''): continue
        data={}
        for c in sh['columns']:
            if c.get('appOnly') or not c.get('col'): continue  # app-only columns have no Excel cell
            ci=column_index_from_string(c['col'])
            v=wv.cell(r,ci).value
            if v in (None,''): continue
            fv=wf.cell(r,ci).value
            isf=isinstance(fv,str) and fv.startswith('=')
            if (not isf) or c.get('id'):
                data[c['key']]=val(v)
        data['_row']=r-4; recs.append(data)
    seed[sh['name']]=recs
for r in seed.get('WO_Lines',[]): r.pop('qty_issued',None)
json.dump(seed,open(SEED_OUT,'w'),indent=1,default=str,ensure_ascii=False)
for k,v in seed.items(): print(k,len(v))
print('Wrote',SCHEMA_OUT,'and',SEED_OUT)
