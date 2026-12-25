import type { Config } from 'tailwindcss'

const config: Config = {
  content: [
    './pages/**/*.{js,ts,jsx,tsx,mdx}',
    './components/**/*.{js,ts,jsx,tsx,mdx}',
    './app/**/*.{js,ts,jsx,tsx,mdx}',
    './lib/**/*.{js,ts,jsx,tsx}',
  ],
  theme: {
    extend: {
      colors: {
        empire: {
          // Blue & gold palette ("Own your power").
          gold:    '#E0B23A',
          'gold-light': '#F2CD6B',
          'gold-dark':  '#9A7514',
          navy:    '#0B2A5B',
          'navy-light': '#163D7A',
          'navy-dark':  '#06183A',
          cream:   '#F3F6FB',
          charcoal:'#1E2533',
          sun:     '#F5C542',
        },
      },
      fontFamily: {
        heading: ['Plus Jakarta Sans', 'Inter', 'system-ui', 'sans-serif'],
        body:    ['Inter', 'system-ui', 'sans-serif'],
      },
      backgroundImage: {
        'gold-gradient': 'linear-gradient(135deg, #C9971F 0%, #E0B23A 45%, #F5D57A 100%)',
        'energy-gradient': 'linear-gradient(160deg, #06183A 0%, #0B2A5B 50%, #1B4A94 100%)',
      },
      animation: {
        'fade-up':   'fadeUp 0.6s ease-out forwards',
        'fade-in':   'fadeIn 0.4s ease-out forwards',
      },
      keyframes: {
        fadeUp: {
          '0%':   { opacity: '0', transform: 'translateY(20px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
        fadeIn: {
          '0%':   { opacity: '0' },
          '100%': { opacity: '1' },
        },
      },
    },
  },
  plugins: [],
}
export default config
