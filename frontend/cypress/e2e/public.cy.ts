describe('Public Website', () => {
  beforeEach(() => {
    cy.intercept('GET', '/api/content/*').as('getContent')
    cy.intercept('GET', '/api/portfolio').as('getPortfolio')
    cy.intercept('POST', '/api/visit').as('recordVisit')
  })

  describe('Home Page', () => {
    beforeEach(() => {
      cy.visit('/')
      cy.wait('@getContent')
    })

    it('renders the hero section', () => {
      cy.get('header').should('exist')
      cy.contains('Empire International').should('be.visible')
    })

    it('shows navigation links', () => {
      cy.get('nav').should('exist')
      cy.contains('About').should('be.visible')
      cy.contains('Services').should('be.visible')
      cy.contains('Portfolio').should('be.visible')
      cy.contains('Contact').should('be.visible')
    })

    it('records a page visit', () => {
      cy.wait('@recordVisit').its('request.body.pagePath').should('eq', '/')
    })

    it('navigates to About page', () => {
      cy.contains('About').click()
      cy.url().should('include', '/about')
    })

    it('navigates to Services page', () => {
      cy.contains('Services').click()
      cy.url().should('include', '/services')
    })

    it('navigates to Portfolio page', () => {
      cy.contains('Portfolio').click()
      cy.url().should('include', '/portfolio')
    })
  })

  describe('Portfolio Page', () => {
    beforeEach(() => {
      cy.visit('/portfolio')
    })

    describe('Solar Energy Page', () => {
      it('shows the solar landing page and its contact link', () => {
        cy.visit('/solar-energy')
        cy.contains('A brighter way to').should('be.visible')
        cy.contains('Empire International Solar').should('be.visible')
        cy.contains('Talk to our team').should('have.attr', 'href', '/contact')
      })
    })

    it('shows the portfolio header', () => {
      cy.contains('Portfolio').should('be.visible')
    })

    it('shows category filters', () => {
      cy.contains('All').should('be.visible')
    })
  })

  describe('Contact Page', () => {
    beforeEach(() => {
      cy.visit('/contact')
    })

    it('shows the contact form', () => {
      cy.get('form').should('exist')
      cy.get('input[type="text"]').should('exist')
      cy.get('textarea').should('exist')
    })

    it('validates required fields', () => {
      cy.get('button[type="submit"]').click()
      cy.get('input:invalid').should('exist')
    })

    it('submits contact form successfully', () => {
      cy.get('input[placeholder="John Doe"]').type('Test User')
      cy.get('input[type="email"]').type('test@example.com')
      cy.get('textarea').type('This is a test message for Empire International')
      cy.get('button[type="submit"]').click()
      cy.contains('Message sent').should('be.visible')
    })
  })

  describe('Mobile Navigation', () => {
    beforeEach(() => {
      cy.viewport('iphone-x')
      cy.visit('/')
    })

    it('shows hamburger menu on mobile', () => {
      cy.get('[aria-label="Toggle menu"]').should('be.visible')
    })

    it('opens and closes mobile menu', () => {
      cy.get('[aria-label="Toggle menu"]').click()
      cy.contains('About').should('be.visible')
      cy.get('[aria-label="Toggle menu"]').click()
    })
  })
})
