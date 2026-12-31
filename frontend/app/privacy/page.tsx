'use client'
import LegalPage from '@/components/public/LegalPage'

export default function PrivacyPage() {
  return (
    <LegalPage
      path="/privacy"
      kicker="Your information"
      title="Privacy Policy"
      updated="31 December 2026"
      intro="Empire International Limited (“Empire”, “we”, “us”) sells, installs, finances and maintains solar energy systems in Nigeria. This policy explains what personal information we collect through our website, customer portal, app and services, why we collect it, who we share it with, and the rights you have under the Nigeria Data Protection Act 2023."
      sections={(c) => [
        {
          heading: 'Who is responsible for your information',
          body: [
            `Empire International Limited is the data controller for the personal information described in this policy.${c.address ? ` Our office is at ${c.address}.` : ''} Our Head of Legal, HR and Compliance is responsible for how your information is held and protected. For any question about your information, or to use any of your rights, write to ${c.email} for the attention of the Head of Legal, HR and Compliance${c.phone ? `, or call ${c.phone}` : ''}.`,
          ],
        },
        {
          heading: 'What we collect',
          body: [
            'Depending on how you deal with us, we may collect:',
            [
              'Contact details: your name, phone number, email address and the address of the property where a system is, or may be, installed.',
              'What you ask us for: enquiries, chat messages, quote requests and the details of your property and power needs.',
              'Site assessment and installation records: notes and photos of your property and equipment. Photos taken by our staff on site can carry the date, time and location (GPS) of the visit, as proof of the work.',
              'Identity checks for financing: if you buy on instalments or financing, the identity and guarantor details needed to approve it.',
              'Payments: the amounts you pay, when and how. Card payments are handled by Paystack; we do not see or store your full card details.',
              'Your portal account: your username, the documents you sign electronically, and the notices we send you.',
              'System information: for systems with remote monitoring or a remote shut-off device, information about the system and its status, as set out in your agreement.',
              'Website visits: the pages you visit, the site that sent you, your browser, your IP address and the approximate location worked out from it (country and city).',
            ],
          ],
        },
        {
          heading: 'Why we use it',
          body: [
            'We use your information only for these purposes, and on these legal bases:',
            [
              'To answer your enquiry, assess your property and prepare a quote (at your request, before a contract).',
              'To deliver, install, maintain and support your system, and to keep the warranty and service records (to perform our contract with you).',
              'To approve and manage instalments and financing, collect payments and, where your agreement provides for it, monitor the system and switch power off when payments are overdue (to perform our contract with you).',
              'To keep accounting, tax and invoicing records (because the law requires it).',
              'To keep our website, portal and systems secure and to improve them (our legitimate interests).',
              'To send you news and offers, only where you have agreed. You can stop these at any time.',
            ],
          ],
        },
        {
          heading: 'Who we share it with',
          body: [
            'We do not sell your personal information. We share it only where needed, with:',
            [
              'Our staff, technicians and installers who work on your enquiry or system.',
              'Suppliers and service providers who help us deliver our services, such as payment processing (Paystack), banks, email, website hosting and security, and connectivity for monitored systems. Some of our staff tools use an artificial intelligence service, for example to read the label on equipment from a photo. These providers may only use your information to provide their service to us.',
              'Financing partners and guarantors, where you buy on financing.',
              'Government bodies, regulators and courts, where the law requires it.',
            ],
            'Some of these providers may process information outside Nigeria. Where they do, we use them only where the Nigeria Data Protection Act 2023 allows it and with safeguards for your information.',
          ],
        },
        {
          heading: 'How long we keep it',
          body: [
            'We keep your information only as long as we need it for the purposes above. Records of your contract, payments, installation and warranty are kept for as long as your contract and warranty last, so that we can honour them. A warranty or maintenance plan can run for up to 10 years, so we may keep these records for up to 10 years, and longer only where the law requires us to keep accounting and tax records.',
            'Photos taken to read equipment labels during a site visit are deleted 30 days after the installation is complete, or 60 days after the assessment if there is no installation. Before-and-after installation photos are kept as the record of the work.',
          ],
        },
        {
          heading: 'How we protect it',
          body: [
            'Access to customer information is limited to the staff who need it, each with their own login, and important changes are recorded in an audit log. Our website and portal use encrypted connections. No system is perfectly secure; if a breach puts your rights at risk, we will tell you and the Nigeria Data Protection Commission as the law requires.',
          ],
        },
        {
          heading: 'Cookies and your device',
          body: [
            'Our website and app store a few small items on your device so they work: for example, to keep you signed in to the portal, to remember a referral code you arrived with, and to remember your notification choices. We do not use advertising cookies.',
          ],
        },
        {
          heading: 'Your rights',
          body: [
            'Under the Nigeria Data Protection Act 2023 you have the right to:',
            [
              'ask for a copy of the personal information we hold about you;',
              'ask us to correct information that is wrong or incomplete;',
              'ask us to delete your information, where we no longer need it or have no legal reason to keep it;',
              'object to, or ask us to restrict, how we use it;',
              'receive your information in a common electronic format;',
              'withdraw your consent at any time, where we rely on it (this does not affect what was done before).',
            ],
            `To use any of these rights, write to ${c.email} for the attention of the Head of Legal, HR and Compliance. We will reply within the time the law allows. If you are not satisfied with our answer, you can complain to the Nigeria Data Protection Commission.`,
          ],
        },
        {
          heading: 'Children',
          body: ['Our services are for adults. We do not knowingly collect information from children.'],
        },
        {
          heading: 'Changes to this policy',
          body: ['We may update this policy. The date at the top shows when it last changed. If a change is important, we will tell our customers through the portal.'],
        },
      ]}
    />
  )
}
