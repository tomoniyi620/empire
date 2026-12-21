'use client'
import { BadgeDollarSign, CarFront, KeyRound, Users } from 'lucide-react'
import DivisionPage from '@/components/public/DivisionPage'

export default function AutomobilePage() {
  return (
    <DivisionPage
      section="automobile"
      projectCategory="Automobile"
      path="/automobile"
      imageSlot="automobile_page"
      icon={CarFront}
      automobileEmail
      serviceIcons={[BadgeDollarSign, KeyRound, Users]}
      defaults={{
        eyebrow: 'Empire Automobile',
        title: 'Cars that',
        title_highlight: 'keep you moving.',
        intro: 'Empire International buys and sells quality vehicles and manages cars for owners who want them earning an income.',
        points: 'Car sales, Fleet management, Monthly payment plans for operators',
        services_title: 'What we do',
        services_intro: 'Whether you want to buy a car or put one to work, our team handles the details.',
        service1_title: 'Car sales',
        service1_text: 'Choose from vehicles we have sourced and checked, with clear pricing and paperwork.',
        service2_title: 'Fleet management for car owners',
        service2_text: 'Hand your car to us. We place it with a trusted operator, collect the monthly payments and pay you after our management fee.',
        service3_title: 'Cars for operators',
        service3_text: 'Drivers and transport businesses can run a car from our fleet and pay monthly.',
        cta_title: 'Looking for a car, or have one to put to work?',
        cta_text: 'Tell us what you need and our automobile team will get back to you.',
      }}
    />
  )
}
