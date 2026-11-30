describe('Authentication', () => {
  beforeEach(() => {
    cy.adminLogout()
  })

  describe('Login Page', () => {
    beforeEach(() => {
      cy.visit('/login')
    })

    it('displays the login form', () => {
      cy.get('input[placeholder="Enter username"]').should('be.visible')
      cy.get('input[type="password"]').should('be.visible')
      cy.get('button[type="submit"]').should('be.visible')
    })

    it('shows error on invalid credentials', () => {
      cy.get('input[placeholder="Enter username"]').type('wronguser')
      cy.get('input[type="password"]').type('wrongpassword')
      cy.get('button[type="submit"]').click()
      cy.contains('Invalid credentials', { timeout: 5000 }).should('be.visible')
    })

    it('redirects to admin on successful login', () => {
      cy.intercept('POST', '/api/auth/login').as('login')
      cy.get('input[placeholder="Enter username"]').type(Cypress.env('adminUser'))
      cy.get('input[type="password"]').type(Cypress.env('adminPass'))
      cy.get('button[type="submit"]').click()
      cy.wait('@login').its('response.statusCode').should('eq', 200)
      cy.url({ timeout: 5000 }).should('include', '/admin')
    })

    it('toggles password visibility', () => {
      cy.get('input[type="password"]').should('have.attr', 'type', 'password')
      cy.get('button[aria-label]').last().click()
      cy.get('input[type="text"][placeholder="Enter password"]').should('exist')
    })
  })

  describe('Admin Protection', () => {
    it('redirects unauthenticated user away from admin', () => {
      cy.visit('/admin')
      cy.url({ timeout: 5000 }).should('include', '/login')
    })

    it('allows authenticated admin to access admin panel', () => {
      cy.adminLogin()
      cy.visit('/admin')
      cy.contains('Dashboard', { timeout: 5000 }).should('be.visible')
    })
  })
})
