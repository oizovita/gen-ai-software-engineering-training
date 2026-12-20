## ADDED Requirements

### Requirement: Actor types and authentication
The system SHALL distinguish three actor types: `CARDHOLDER` (customer authenticated through the bank's customer identity provider), `STAFF` (employee authenticated through corporate SSO with multi-factor authentication) and `SYSTEM` (processor webhooks and internal jobs, authenticated by signature or service identity). Cardholder endpoints (`/v1/...`) SHALL accept only cardholder tokens; internal endpoints (`/internal/v1/...`) SHALL accept only staff tokens carrying an MFA claim and SHALL be reachable only from the corporate network. Staff tokens SHALL have a lifetime of at most 15 minutes, and roles SHALL be read from the token on every request.

#### Scenario: Cardholder token on internal API
- **WHEN** a request with a cardholder token calls an `/internal/v1` endpoint
- **THEN** the system responds `401` with `UNAUTHENTICATED`

#### Scenario: Staff token without MFA
- **WHEN** a staff token without an MFA claim calls an internal endpoint
- **THEN** the system responds `401` with `MFA_REQUIRED`

### Requirement: Cardholder ownership
A cardholder SHALL be able to access only cards they own (the customer who created the card). Any request referencing a card or account the cardholder does not own SHALL be answered with `404` (`CARD_NOT_FOUND` / `ACCOUNT_NOT_FOUND`), indistinguishable from a non-existent id.

#### Scenario: Access to foreign card
- **WHEN** cardholder A requests card details of a card owned by cardholder B
- **THEN** the system responds `404` with `CARD_NOT_FOUND`

### Requirement: Staff roles and permission matrix
Staff authorization SHALL be deny-by-default and role-based, with roles `SUPPORT_AGENT`, `COMPLIANCE_OFFICER` and `FRAUD_ANALYST`. A staff member MAY hold several roles; their permissions are the union. Permissions SHALL be exactly:

| Operation | Cardholder (own card) | Support agent | Compliance officer | Fraud analyst |
|---|---|---|---|---|
| Create card | yes | no | no | no |
| List/view card (masked) | yes | yes | yes | yes |
| Reveal card details | yes | no | no | no |
| View transactions | yes | yes | yes | yes |
| View audit trail | no | yes | yes | yes |
| Export audit trail | no | no | yes | no |
| Place `CARDHOLDER` hold | yes | yes (on customer request) | no | no |
| Lift `CARDHOLDER` hold | yes | no | no | no |
| Place `FRAUD` hold | no | yes | no | yes |
| Lift `FRAUD` hold | no | no | no | yes |
| Place `COMPLIANCE` hold | no | no | yes | no |
| Lift `COMPLIANCE` hold | no | no | yes | no |
| Set/change limits | yes | no | no | no |
| Change nickname | yes | no | no | no |
| Close card | yes | no | no | no |

#### Scenario: Support agent lifts fraud hold
- **WHEN** a support agent attempts to lift a `FRAUD` hold
- **THEN** the system responds `403` with `FORBIDDEN`, the hold remains, and an `ACCESS_DENIED` audit event is recorded

#### Scenario: Fraud analyst places fraud hold
- **WHEN** a fraud analyst places a `FRAUD` hold with a valid reason
- **THEN** the hold is placed

#### Scenario: Unknown role
- **WHEN** a staff token carries no recognized card role
- **THEN** every internal card endpoint responds `403` with `FORBIDDEN`

### Requirement: No self-service through staff tools
A staff member SHALL NOT be able to view or act on cards owned by their own customer record via internal endpoints. The staff identity to customer id mapping SHALL be provided by the identity service.

#### Scenario: Staff looks up own card
- **WHEN** a fraud analyst who is also a bank customer looks up their own card in the console
- **THEN** the system responds `403` with `SELF_ACCESS_FORBIDDEN` and records an `ACCESS_DENIED` audit event

### Requirement: Service-to-service least privilege
The card service SHALL use dedicated credentials per dependency, scoped to the minimum operations needed (processor: card management and display tokens only; accounts service: read ownership and status only). The application database role SHALL have no `UPDATE` or `DELETE` privilege on the audit event table.

#### Scenario: Application attempts audit update
- **WHEN** the application database role issues an `UPDATE` on the audit event table
- **THEN** the database rejects it with a permission error
