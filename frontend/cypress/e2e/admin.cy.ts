describe('Admin Dashboard', () => {
  beforeEach(() => {
    cy.adminLogin()
  })

  afterEach(() => {
    cy.adminLogout()
  })

  describe('Dashboard', () => {
    beforeEach(() => {
      cy.visit('/admin')
    })

    it('shows the dashboard with stat cards', () => {
      cy.contains('Welcome back').should('be.visible')
      cy.contains('Today').should('be.visible')
      cy.contains('Quick Actions').should('be.visible')
    })

    it('shows navigation sidebar', () => {
      cy.contains('Content Editor').should('be.visible')
      cy.contains('Portfolio').should('be.visible')
      cy.contains('Analytics').should('be.visible')
    })
  })

  describe('Content Editor', () => {
    beforeEach(() => {
      cy.visit('/admin/content')
    })

    it('shows content sections', () => {
      cy.contains('Content Editor').should('be.visible')
      cy.contains('Hero Section', { timeout: 8000 }).should('be.visible')
    })

    it('can expand and collapse sections', () => {
      cy.contains('About Section').click()
      cy.contains('About Title').should('be.visible')
      cy.contains('About Section').click()
      cy.contains('About Title').should('not.exist')
    })

    it('can search content', () => {
      cy.get('input[placeholder="Search content..."]').type('hero')
      cy.contains('Hero Section').should('be.visible')
    })

    it('can edit a text field', () => {
      cy.contains('Hero Section').click()
      cy.get('input').first().clear().type('Test Headline Update')
      cy.contains('Save').first().click()
      cy.contains('Content saved!', { timeout: 5000 }).should('be.visible')
    })
  })

  describe('Portfolio Manager', () => {
    beforeEach(() => {
      cy.visit('/admin/portfolio')
    })

    it('shows the portfolio manager', () => {
      cy.contains('Portfolio Manager').should('be.visible')
      cy.contains('Add Project').should('be.visible')
    })

    it('can open the add project modal', () => {
      cy.contains('Add Project').click()
      cy.contains('Add Portfolio Project').should('be.visible')
      cy.get('input[placeholder="URL or pick from library"]').should('have.length.at.least', 1)
    })

    it('creates a new portfolio item', () => {
      cy.intercept('POST', '/api/admin/portfolio').as('createItem')
      cy.contains('Add Project').click()
      cy.get('input').first().type('Cypress Test Project')
      cy.get('textarea').type('A project created by Cypress tests')
      cy.contains('Save Project').click()
      cy.wait('@createItem').its('response.statusCode').should('eq', 200)
      cy.contains('Project created!', { timeout: 5000 }).should('be.visible')
    })

    it('can cancel the modal', () => {
      cy.contains('Add Project').click()
      cy.contains('Cancel').click()
      cy.contains('Add Portfolio Project').should('not.exist')
    })
  })

  describe('Media Library', () => {
    beforeEach(() => {
      cy.visit('/admin/media')
    })

    it('shows the media library', () => {
      cy.contains('Media Library').should('be.visible')
      cy.contains('Drag & drop images').should('be.visible')
    })
  })

  describe('Analytics', () => {
    beforeEach(() => {
      cy.visit('/admin/analytics')
    })

    it('shows the analytics page', () => {
      cy.contains('Analytics').should('be.visible')
      cy.contains('Daily Visitors').should('be.visible')
      cy.contains('Visitor Locations').should('be.visible')
    })

    it('shows KPI cards', () => {
      cy.contains('Today').should('be.visible')
      cy.contains('Last 7 Days').should('be.visible')
      cy.contains('Last 30 Days').should('be.visible')
    })
  })

  describe('Navigation', () => {
    it('navigates between admin pages', () => {
      cy.visit('/admin')
      cy.contains('Content Editor').click()
      cy.url().should('include', '/admin/content')
      cy.contains('Portfolio').first().click()
      cy.url().should('include', '/admin/portfolio')
    })

    it('links back to public site', () => {
      cy.visit('/admin')
      cy.contains('View Site').click()
      cy.url().should('eq', Cypress.config('baseUrl') + '/')
    })
  })
})
