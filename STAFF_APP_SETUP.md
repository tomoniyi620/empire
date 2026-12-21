# Empire Solar Operations: staff app (phase 1)

The staff app lives inside the Empire website at **/staff/**. It replaces the operations workbooks:
staff type into the same tabs and columns as the blue cells, and the app works out every grey
(calculated) column, such as prices, VAT, deposits, instalments, balances, statuses and alerts,
the same way the workbook formulas do.

## Who sees what

Access follows the department workbooks (the "TYPE IN THESE TABS" list on each Start_Here tab):

| Department | Can add and change | Can view only |
|---|---|---|
| Sales | Leads, Customers, Quotations, Quotation lines, Sales, Marketers, Extended warranty | Invoices, Invoice lines, Payments, Referral payments, Work orders, Items, Package BOM, Employees (no pay or bank columns) |
| Finance | Invoices, Invoice lines, Payments, Post-dated cheques, Referral payments, Expenses, Misc costs | Customers, Quotations, Quotation lines, Sales, Marketers, Extended warranty, Purchase orders, Work orders, Inventory, Employees (no pay or bank columns) |
| Operations and warehouse | Purchase orders, PO lines, Work orders, WO lines, Inventory, Stock movements, Maintenance, Warranty claims, Suppliers, Technicians | Customers, Quotation lines, Sales, Invoices, Payments, Items, Package BOM |
| Admin / Super Admin | Everything, plus Settings and deleting rows | |

The server checks these rules on every request. Hiding a button in the app is not the only safeguard.

## Install

1. Copy the files from this package into your `empire` folder, keeping the folder structure. Replace the existing files when asked.
2. Build as usual: `./build.sh`
3. Deploy the new `dist/investments-1.0.0.jar` and restart the service (see DEPLOY.md, "Updating").

On first start the app:
- changes the `users.role` column to plain text if MySQL created it as an ENUM, so the new Staff role can be saved;
- adds a `department` column to `users` and creates the `ops_records` table;
- imports the current workbook data from `backend/src/main/resources/ops/ops-seed.json` (only when `ops_records` is empty).

## Before go-live: refresh the starting data

The included data is the workbook as of 8 December 2026. If the workbooks change before you deploy, rebuild the data first:

```
pip install openpyxl
python tools/workbook_to_app.py --master Empire_Operations_Workbook_2026_Actual.xlsx --sales Empire_Sales.xlsx --finance Empire_Finance.xlsx --operations Empire_Operations_and_Warehouse.xlsx
```

Then build and deploy. After go-live, stop typing into the Excel files. Each tab has an **Excel** button that downloads its current rows.

## Add staff

Admin → Users → Add User → Role **Staff (department app)** → choose the department.

## Put it on a phone

1. Open `https://<your domain>/login` on the phone and sign in.
2. Add it to the home screen:
   - **iPhone (Safari):** tap Share, then Add to Home Screen.
   - **Android (Chrome):** tap ⋮, then Install app (or Add to Home screen).
3. It opens full screen with the Empire icon. Staff go straight to their department.

The phone install needs HTTPS, which the Nginx and Certbot setup in DEPLOY.md provides.

## Loan simulator

Open **Loans** in the bottom bar. Pick a package (or enter a custom price), then change the deposit %, term, APR, discount or maintenance.
It shows the upfront payment (deposit + VAT), the monthly instalment, the total interest, the total the customer pays, a term comparison
(3 to 24 months) and the full repayment schedule with due dates. **Share estimate** sends a plain-text summary to WhatsApp or SMS.
**Start sale** (Sales staff and admins) opens a new Sales entry with the package, deposit and term already filled in.
The maths is the same as the Sales tab: for example, Starter at 60% deposit, 25% APR over 12 months is ₦244,416 a month.

## Outside portals (customers, technicians, suppliers, marketers)

Everyone signs in at the same `/login` page and lands in their own portal at **/portal/**. Each portal login is linked to one row
(Customers, Technicians, Suppliers or Marketers) and sees only that row's records.

| Portal | What they can do | Reviewed by |
|---|---|---|
| Customer | Finance application (applicant, employment, Schedule B order details, both guarantors' Schedule D, consent) with document uploads; sign their part of Schedule C after the technician records the equipment; see balance, instalments, payments, invoices, installation status and bank details; download the flier and booklet | Finance (application), Operations (Schedule C) |
| Technician | Accept the MOU; see assigned work orders with customer phone, map link and equipment list; installed equipment record (Schedule C) with serial numbers and nameplate photos; full QA/QC checklist QC-01 (104 checks, hold points, test readings, punch list, photos, result); see fees owed | Operations |
| Supplier | See purchase orders once sent (lines, totals, deposit, balance, due date); accept or decline with a delivery date and attach a pro-forma | Operations |
| Marketer | Update phone and bank details; submit leads; see their leads, referred sales, commission earned, paid and owed; share the flier and booklet on WhatsApp | Sales |

**Nothing goes into the tabs until staff approve it.** Staff open **Portals** in the bottom bar, review the form and documents,
then **Approve** (the details are copied into the tabs) or **Send back** with a note (the sender fixes it and sends it again).

What approving does:
- **Lead:** adds a row to Leads (source: Marketer referral, credited to the marketer).
- **Marketer details:** updates phone and bank details in Marketers.
- **Finance application:** updates the customer's contact details and guarantor names and phones in Customers, and sets KYC complete when all documents are uploaded. Verify employment with the HR letter before approving (clause 5.4).
- **Installed equipment record:** marks each serial number Installed in Inventory (adds units not yet in Inventory), sets the sale and work order on it, and completes the work order. The customer can then sign their part.
- **Customer Schedule C:** sets Schedule C signed = Yes on the work order.
- **QA/QC:** sets the QC result on the work order, and status QC passed unless the result is Rejected.
- **MOU:** records the acceptance on the technician's row.
- **PO confirmation:** sets the delivery date and adds the supplier's note to the purchase order.

### Creating portal logins

Staff app → Portals → **Logins**. Sales creates customer and marketer logins, Finance creates customer logins, Operations creates
technician and supplier logins (admins can create any). Pick the name from the list (it must already be in the tab), tap
**Create login**, then **WhatsApp** to send the username and temporary password. The password is shown once; the person chooses their
own the first time they sign in. **New password** and **Switch off** are on the same screen.

### Private documents: set this up before go-live

IDs, BVN slips, bank statements and photos are never given a public link. They open only for the person who uploaded them and
the reviewing department (customers' documents: Finance; technicians': Operations; suppliers': Operations and Finance; marketers':
Sales and Finance), plus admins.

Your existing R2 bucket is served publicly through `uploads.tailoredprecisely.com`, so it must not hold these files. Choose one:

1. **Recommended:** in Cloudflare, create a new R2 bucket (for example `empire-private`) and do not connect a public domain to it. Then add
   `empire.private.r2-bucket=empire-private` to `/opt/empire/application.properties` on the server, then
   `sudo systemctl restart empire-investments`. It uses your existing R2 keys.
2. Or keep files on the server (the default): `sudo mkdir -p /opt/empire/private-uploads && sudo chown ubuntu /opt/empire/private-uploads`
   (use the `User=` from your service file), and include that folder in your server backups.

## Not yet included (planned next)

- Prefilled documents (agreement, finance application, work order, Schedule C, QA/QC, delivery schedule, MOU)
- Payroll, VAT summary and profitability tabs (these stay in the master workbook for now). Company loans and loan repayments are in the app (admins only).
- Solarcare extended-warranty pricing from Warranty_Rates (type the price in "Price override" for now)

## Sharing the app

- **Direct link:** `https://www.empireinvestmentsintl.com/get-app`. The page explains how to install the app on iPhone and Android, has a Sign in button and shows a QR code.
- **Invite from the app:** on the staff home screen, "Invite people to the app" sends that link by WhatsApp, SMS, email or your phone's share menu. Marketers have the same card in their portal.
- **Logins:** Portals, then Logins. After you create or reset a login, send it by WhatsApp, SMS or email. The password is shown only once.
- **Loan estimates:** the loan simulator sends the estimate by WhatsApp, SMS or email.
- **Print:** `Documents/Empire_App_QR_Card_4x6.png` (flier, booklet, counter card) and `Documents/Empire_App_QR_Sticker_3x3.png` (inverter and battery stickers). Both QR codes open the Get the app page.
- If the website address changes, make new QR codes with `python3 tools/make_qr.py https://NEW-ADDRESS`.

## Messages, problem reports and feedback

- **Messages:** every portal user (customer, technician, supplier, marketer) has a Message Empire button. They can send text and photos. Staff answer from the message icon at the top of the staff app (red number = unread) or Portals, then Messages. Who answers:
  - Customers: Sales, Finance and Operations
  - Technicians: Operations
  - Suppliers: Operations and Finance
  - Marketers: Sales and Finance
  - Admins see everything. Anyone in the department can reply; replies show as "Empire".
- **Report a problem (customers):** the customer picks the problem, describes it, can choose the unit by serial number and add photos. It goes straight into **Warranty Claims** as an Open claim (reported by "Customer app: name") and into Operations' Portal forms to acknowledge. Follow it up on the claim: technician, action, status, date resolved. The customer sees the claim and its status under My service requests.
- **Feedback:** everyone can rate Empire 1 to 5 stars with comments. After an installation is completed, customers are asked to rate it and the technician. Feedback is saved in the new **Feedback** tab (Operations can update Follow-up and Staff notes; Sales can view). Technicians show **Average rating** and **Ratings received** on their row, and see their rating in their portal.
- The Feedback tab and the technician rating columns exist only in the app, not in the Excel workbooks. `tools/workbook_to_app.py` keeps them when you regenerate the schema.
