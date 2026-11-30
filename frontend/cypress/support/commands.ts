declare global {
  namespace Cypress {
    interface Chainable {
      adminLogin(username?: string, password?: string): Chainable<void>
      adminLogout(): Chainable<void>
    }
  }
}

Cypress.Commands.add('adminLogin', (
  username = Cypress.env('adminUser'),
  password = Cypress.env('adminPass')
) => {
  cy.request({
    method: 'POST',
    url: `${Cypress.env('apiUrl')}/auth/login`,
    body: { username, password },
    failOnStatusCode: false,
  }).then((resp) => {
    if (resp.status === 200) {
      cy.setCookie('empire_token', resp.body.token)
      cy.setCookie('empire_user', JSON.stringify({
        username: resp.body.username,
        email: resp.body.email,
        role: resp.body.role,
        token: resp.body.token,
      }))
    }
  })
})

Cypress.Commands.add('adminLogout', () => {
  cy.clearCookie('empire_token')
  cy.clearCookie('empire_user')
})

export {}
