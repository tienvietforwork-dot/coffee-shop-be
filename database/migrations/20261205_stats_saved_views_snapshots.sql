-- Run once against the shared PostgreSQL database used by app-stats.
CREATE TABLE IF NOT EXISTS public.stats_saved_views (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    from_date DATE NOT NULL,
    to_date DATE NOT NULL,
    granularity VARCHAR(10) NOT NULL DEFAULT 'day'
        CHECK (granularity IN ('day', 'week', 'month')),
    channel VARCHAR(20)
        CHECK (channel IS NULL OR channel IN ('COUNTER', 'QR', 'ONLINE')),
    order_type VARCHAR(20)
        CHECK (order_type IS NULL OR order_type IN ('DINE_IN', 'TAKE_AWAY', 'DELIVERY')),
    category_id BIGINT REFERENCES public.categories(id) ON DELETE SET NULL,
    top_n INT NOT NULL DEFAULT 20 CHECK (top_n IN (10, 20, 50, 100)),
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_by VARCHAR(100),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    del_flag BOOLEAN NOT NULL DEFAULT FALSE,
    CHECK (from_date <= to_date)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_stats_saved_views_owner_name
    ON public.stats_saved_views (created_by, lower(name)) WHERE NOT del_flag;
CREATE INDEX IF NOT EXISTS idx_stats_saved_views_owner_updated
    ON public.stats_saved_views (created_by, updated_at DESC) WHERE NOT del_flag;

CREATE TABLE IF NOT EXISTS public.stats_daily_snapshots (
    report_date DATE PRIMARY KEY,
    completed_orders BIGINT NOT NULL DEFAULT 0,
    revenue NUMERIC(14,2) NOT NULL DEFAULT 0,
    average_order_value NUMERIC(14,2) NOT NULL DEFAULT 0,
    customers BIGINT NOT NULL DEFAULT 0,
    cancelled_orders BIGINT NOT NULL DEFAULT 0,
    cancel_rate NUMERIC(7,4) NOT NULL DEFAULT 0,
    generated_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_stats_daily_snapshots_generated
    ON public.stats_daily_snapshots (generated_at DESC);
