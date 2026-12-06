# 15: Reveal card details (display session)

**What to build:** After step-up, a cardholder can view their card's full number, expiry and CVV in the app through the processor's secure iframe/SDK. The Card Service only hands out a short-lived display token and never sees the details. See spec "Customer API" and ADR-0002.

**Blocked by:** 04

**Status:** ready-for-agent

- [ ] `POST /v1/cards/{id}/display-session` requires SCA and returns {display_token, expires_at} from the processor.
- [ ] Allowed for `ACTIVE` cards, including frozen ones. `PENDING` and `CLOSED` return 409.
- [ ] Processor failure returns 503.
- [ ] Each reveal writes a `CARD_DETAILS_REVEALED` audit entry. The display token is not logged.
- [ ] No PAN or CVV passes through the service. The fake processor returns only a token.
