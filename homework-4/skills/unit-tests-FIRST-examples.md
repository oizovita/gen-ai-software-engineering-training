# FIRST Unit Tests: Examples

Reference for [unit-tests-FIRST.md](unit-tests-FIRST.md). Load on demand.

## Fast

Bad: the test reads a real file and sleeps.

```python
def test_load_config_reads_file():
    time.sleep(2)
    assert load_config("/etc/app/config.yaml")["retries"] == 3
```

Good: the file access is replaced by an in-memory string.

```python
def test_load_config_returns_retries_from_yaml():
    config = parse_config("retries: 3")
    assert config["retries"] == 3
```

## Independent

Bad: the second test depends on the first one having set a global.

```python
cart = []

def test_add_item():
    cart.append("book")
    assert len(cart) == 1

def test_remove_item():
    cart.remove("book")  # fails if run alone
```

Good: each test builds its own state.

```python
def test_remove_item_deletes_it_from_cart():
    cart = Cart(items=["book"])
    cart.remove("book")
    assert cart.items == []
```

## Repeatable

Bad: the result depends on the current date.

```python
def test_is_expired():
    assert is_expired(date(2024, 1, 1)) is True
```

Good: the clock is injected.

```python
def test_is_expired_when_past_today():
    today = date(2026, 6, 1)
    assert is_expired(date(2026, 5, 31), today=today) is True
```

## Self-validating

Bad: no assertion, so the test can never fail.

```python
def test_discount():
    apply_discount(order, 10)
```

Good: one behaviour, one clear assertion.

```python
def test_apply_discount_reduces_total_by_percent():
    order = Order(total_cents=10_000)
    apply_discount(order, percent=10)
    assert order.total_cents == 9_000
```

## Timely

Write the test with the change, or before it. Do not add a test after the fact that only copies the current output. Such a test locks in bugs.

## Naming

- Bad: `test_1`, `test_cart`, `test_works`
- Good: `test_add_item_twice_keeps_quantity_two`, `test_checkout_empty_cart_raises_value_error`
