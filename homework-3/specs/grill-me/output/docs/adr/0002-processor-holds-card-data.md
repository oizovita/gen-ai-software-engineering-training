# 0002. The processor holds all sensitive card data

Status: accepted

## Context

We are a regulated institution subject to PCI DSS. The processor stores PAN and CVV and offers a PCI-compliant iframe/SDK to display them.

## Decision

Our systems never receive, store or log PAN or CVV. We store only the processor's card token, the last 4 digits and the expiry month and year. Full details reach the cardholder only through the processor's display component, using a short-lived display session that requires SCA step-up. Staff see masked data only. Staff cannot search by full PAN; they convert a PAN to a card token in the processor portal.

## Consequences

- The Card Service stays out of PCI DSS cardholder-data scope.
- Fraud workflows that start from a PAN need one extra step in the processor portal.
- Every reveal of card details is audited.
