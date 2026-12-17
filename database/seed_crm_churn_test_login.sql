-- Tao 4 tai khoan demo de thu phan nhom VIP / nguy co roi bo.
-- Chi chay tren database local/staging. Tai khoan demo dung chung mat khau admin123.
-- Don cu >= 120 trieu dat nguong VIP mac dinh 100 trieu.

BEGIN;

DO $$
DECLARE
    demo RECORD;
    v_customer_id BIGINT;
    v_user_id BIGINT;
    v_customer_role_id BIGINT;
BEGIN
    SELECT id INTO v_customer_role_id
    FROM roles WHERE code = 'CUSTOMER' AND active = TRUE LIMIT 1;
    IF v_customer_role_id IS NULL THEN
        RAISE EXCEPTION 'Thieu role CUSTOMER; hay chay database/seed.sql truoc';
    END IF;

    FOR demo IN
        SELECT * FROM (VALUES
            ('0999900101', 'TEST CRM - VIP qua han 31 ngay', 'crm.test.101@example.invalid', 'CRM-DEMO-CHURN-101', 120000000::numeric, 31),
            ('0999900111', 'TEST CRM - VIP qua han 45 ngay', 'crm.test.111@example.invalid', 'CRM-DEMO-CHURN-111', 130000000::numeric, 45),
            ('0999900112', 'TEST CRM - VIP qua han 61 ngay', 'crm.test.112@example.invalid', 'CRM-DEMO-CHURN-112', 150000000::numeric, 61),
            ('0999900113', 'TEST CRM - VIP vua mua',          'crm.test.113@example.invalid', 'CRM-DEMO-VIP-113',   120000000::numeric, 5)
        ) AS v(phone, full_name, email, order_code, amount, age_days)
    LOOP
        INSERT INTO customers (full_name, phone, email, description, created_by)
        VALUES (demo.full_name, demo.phone, demo.email,
                'Du lieu demo CRM; don hoan tat gan nhat ' || demo.age_days || ' ngay truoc.', 'crm-demo')
        ON CONFLICT (phone) WHERE NOT del_flag DO NOTHING;

        SELECT id INTO v_customer_id
        FROM customers WHERE phone = demo.phone AND del_flag = FALSE LIMIT 1;

        INSERT INTO orders (order_code, customer_id, order_type, channel, status, subtotal, total_amount, ordered_at, created_by)
        VALUES (demo.order_code, v_customer_id, 'TAKE_AWAY', 'ONLINE', 'COMPLETED', demo.amount, demo.amount,
                CURRENT_TIMESTAMP - make_interval(days => demo.age_days), 'crm-demo')
        ON CONFLICT (order_code) DO UPDATE
           SET customer_id = EXCLUDED.customer_id,
               status = 'COMPLETED',
               subtotal = EXCLUDED.subtotal,
               total_amount = EXCLUDED.total_amount,
               ordered_at = EXCLUDED.ordered_at,
               del_flag = FALSE;

        INSERT INTO users (username, password_hash, full_name, email, phone, active, customer_id, created_by, del_flag)
        VALUES (demo.phone,
                '$2b$10$adu/nwAFovsEvFlnSXPpKuFE.8MW4roZoET1hYF3zBOR.cBNxMoAW',
                demo.full_name, demo.email, demo.phone, TRUE, v_customer_id, 'crm-demo', FALSE)
        ON CONFLICT (username) WHERE NOT del_flag DO UPDATE
           SET password_hash = EXCLUDED.password_hash,
               full_name = EXCLUDED.full_name,
               email = EXCLUDED.email,
               phone = EXCLUDED.phone,
               customer_id = EXCLUDED.customer_id,
               active = TRUE,
               del_flag = FALSE
        RETURNING id INTO v_user_id;

        INSERT INTO user_roles (user_id, role_id, created_by, del_flag)
        SELECT v_user_id, v_customer_role_id, 'crm-demo', FALSE
        WHERE NOT EXISTS (
            SELECT 1 FROM user_roles
            WHERE user_id = v_user_id AND role_id = v_customer_role_id AND del_flag = FALSE
        );
    END LOOP;
END $$;

COMMIT;

-- Xac nhan cac ho so, don gan nhat va tai khoan da lien ket (khong hien password_hash).
SELECT c.full_name, c.phone, u.username, u.active,
       MAX(o.ordered_at) AS last_completed_order,
       COALESCE(SUM(o.total_amount), 0) AS total_completed_spend
FROM customers c
JOIN users u ON u.customer_id = c.id AND u.del_flag = FALSE
LEFT JOIN orders o ON o.customer_id = c.id AND o.status = 'COMPLETED' AND o.del_flag = FALSE
WHERE c.phone IN ('0999900101', '0999900111', '0999900112', '0999900113')
  AND c.del_flag = FALSE
GROUP BY c.id, c.full_name, c.phone, u.username, u.active
ORDER BY c.phone;
