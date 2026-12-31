'use client'
import LegalPage from '@/components/public/LegalPage'

export default function TermsPage() {
  return (
      <LegalPage
        path="/terms"
        kicker="Using our website"
        title="Terms of Service"
        updated="31 December 2026"
        intro="These terms apply when you use the Empire International Limited (“Empire”, “we”, “us”) website, customer portal and app. By using them, you agree to these terms. The purchase, installation, financing, maintenance and warranty of a system are governed by the agreement you sign with us, which takes priority over these terms."
        sections={(c) => [
          {
            heading: 'Information on this website',
            body: [
              'We work to keep the information on this website accurate, but it is general information. Pictures, package descriptions, savings and power estimates are a guide: what a system can do for you depends on your property, your usage and the equipment chosen, and is confirmed in your quote after a site assessment.',
            ],
          },
          {
            heading: 'Quotes and orders',
            body: [
              'A quote is valid for the period shown on it. Prices are in Naira and include VAT where the quote says so. A quote becomes an order only when you accept it and sign our agreement, and the work is then carried out under that agreement.',
            ],
          },
          {
            heading: 'Your portal account',
            body: [
              [
                'Keep your login details private. You are responsible for what is done with your account; tell us at once if you think someone else has used it.',
                'Give us information that is true and up to date.',
                'Documents you sign electronically in the portal have the same effect as signed paper copies, as stated in each document.',
              ],
            ],
          },
          {
            heading: 'Payments',
            body: [
              'Pay through your portal, by Paystack, or to the Empire bank account shown on your invoice. Cash is accepted only for monthly instalments. Keep the receipt we send you for every payment. Empire will never ask you to pay into a personal account: if you are asked to, do not pay, and contact us.',
            ],
          },
          {
            heading: 'Referrals',
            body: [
              'Referral rewards are earned under the referral rules shown in the portal, as the customer you referred pays.',
            ],
          },
          {
            heading: 'Acceptable use',
            body: [
              'Do not misuse the website, portal or app: for example, by trying to get into accounts or systems that are not yours, interfering with how they work, or using them for anything unlawful.',
            ],
          },
          {
            heading: 'Our content',
            body: [
              'The text, pictures, logos and other content on this website belong to Empire or are used with permission. Do not copy them for commercial use without our written permission.',
            ],
          },
          {
            heading: 'Links to other sites',
            body: ['Links to other websites are for convenience. We are not responsible for their content or how they handle your information.'],
          },
          {
            heading: 'Our responsibility',
            body: [
              'We provide the website, portal and app as they are, and cannot promise they will always be available or free of errors. As far as the law allows, we are not responsible for losses caused by using or being unable to use them. Nothing in these terms limits your rights under Nigerian consumer protection law, or our responsibilities under your signed agreement.',
            ],
          },
          {
            heading: 'Your personal information',
            body: ['How we handle your personal information is explained in our Privacy Policy.'],
          },
          {
            heading: 'Law and disputes',
            body: [
              `These terms are governed by the laws of the Federal Republic of Nigeria. If you have a concern, please contact us first at ${c.email} so we can try to resolve it.`,
            ],
          },
          {
            heading: 'Changes to these terms',
            body: ['We may update these terms. The date at the top shows when they last changed. Using the website after a change means you accept the updated terms.'],
          },
        ]}
      />
  )
}
