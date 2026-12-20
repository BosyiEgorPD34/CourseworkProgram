CREATE TABLE IF NOT EXISTS customers (
                                         id SERIAL PRIMARY KEY,
                                         full_name VARCHAR(120) NOT NULL,
    tax_id VARCHAR(20) NOT NULL UNIQUE,
    phone VARCHAR(30),
    email VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
    );

CREATE TABLE IF NOT EXISTS users (
                                     id SERIAL PRIMARY KEY,
                                     username VARCHAR(60) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'manager'
    );

CREATE TABLE IF NOT EXISTS financial_products (
                                                  id SERIAL PRIMARY KEY,
                                                  name VARCHAR(100) NOT NULL UNIQUE,
    product_type VARCHAR(30) NOT NULL,
    interest_rate NUMERIC(5,2) NOT NULL,
    term_months INTEGER NOT NULL CHECK (term_months > 0)
    );

CREATE TABLE IF NOT EXISTS accounts (
                                        id SERIAL PRIMARY KEY,
                                        customer_id INTEGER NOT NULL REFERENCES customers(id) ON DELETE CASCADE,
    iban VARCHAR(34) NOT NULL UNIQUE,
    currency VARCHAR(3) NOT NULL DEFAULT 'UAH',
    balance NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    status VARCHAR(20) NOT NULL DEFAULT 'active'
    );

CREATE TABLE IF NOT EXISTS contracts (
                                         id SERIAL PRIMARY KEY,
                                         customer_id INTEGER NOT NULL REFERENCES customers(id) ON DELETE CASCADE,
    product_id INTEGER NOT NULL REFERENCES financial_products(id),
    principal_amount NUMERIC(14,2) NOT NULL CHECK (principal_amount > 0),
    start_date DATE NOT NULL DEFAULT CURRENT_DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'active'
    );

CREATE TABLE IF NOT EXISTS transactions (
                                            id SERIAL PRIMARY KEY,
                                            account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    contract_id INTEGER REFERENCES contracts(id) ON DELETE SET NULL,
    tx_type VARCHAR(20) NOT NULL,
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
    );

INSERT INTO financial_products (name, product_type, interest_rate, term_months)
VALUES
    ('Споживчий кредит Стандарт', 'loan', 24.00, 12),
    ('Депозит Накопичувальний', 'deposit', 14.50, 6),
    ('Фінансовий лізинг Авто', 'leasing', 18.00, 36)
    ON CONFLICT (name) DO NOTHING;

INSERT INTO customers (full_name, tax_id, phone, email)
VALUES
    ('Коваленко Олена Сергіївна', '3123456789', '+380501112233', 'olena@example.com'),
    ('Мельник Тарас Ігорович', '3234567890', '+380672223344', 'taras@example.com')
    ON CONFLICT (tax_id) DO NOTHING;