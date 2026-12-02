CREATE TABLE printer_layout_profiles (
    id UUID PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    format VARCHAR(16) NOT NULL DEFAULT 'image' CHECK (format IN ('image', 'driver')),
    layout JSONB NOT NULL,
    native_settings JSONB NOT NULL DEFAULT '{}'::jsonb,
    include_print_time BOOLEAN NOT NULL DEFAULT TRUE,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by VARCHAR(128) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX uq_printer_layout_profiles_name ON printer_layout_profiles (lower(name));
CREATE UNIQUE INDEX uq_printer_layout_profiles_default
    ON printer_layout_profiles (is_default) WHERE is_default;
