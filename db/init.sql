SET client_encoding = 'UTF8';
SET timezone = 'UTC';

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE circuito (
    id      TEXT PRIMARY KEY,
    nombre  TEXT NOT NULL,
    zona    TEXT NOT NULL
);

CREATE TABLE transformador (
    id           TEXT PRIMARY KEY CHECK (id ~ '^T-\d{3}$'),
    nombre       TEXT NOT NULL,
    circuito_id  TEXT NOT NULL REFERENCES circuito (id),
    lat          DOUBLE PRECISION CHECK (lat BETWEEN -90 AND 90),
    lon          DOUBLE PRECISION CHECK (lon BETWEEN -180 AND 180),
    zona         TEXT NOT NULL
);

CREATE TABLE medidor (
    id              TEXT PRIMARY KEY
                    CHECK (id ~ '^SM-\d{4}$' OR id ~ '^MACRO-T-\d{3}$'),
    transformer_id  TEXT NOT NULL REFERENCES transformador (id),
    es_macro        BOOLEAN NOT NULL,
    CONSTRAINT medidor_macro_coherente CHECK (es_macro = (id LIKE 'MACRO-T-%'))
);

CREATE UNIQUE INDEX medidor_un_macro_por_transformador
    ON medidor (transformer_id) WHERE es_macro;

CREATE INDEX medidor_por_transformador ON medidor (transformer_id);
CREATE INDEX transformador_por_circuito ON transformador (circuito_id);

CREATE TABLE catalogo_evento (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z0-9_]*$'),
    descripcion  TEXT NOT NULL,
    es_critico   BOOLEAN NOT NULL DEFAULT FALSE,
    activo       BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT catalogo_critico_activo CHECK (activo OR NOT es_critico),
    CONSTRAINT catalogo_normal_fijo CHECK (codigo <> 'NORMAL' OR (activo AND NOT es_critico))
);

INSERT INTO catalogo_evento (codigo, descripcion, es_critico) VALUES
    ('NORMAL',       'Lectura ordinaria sin evento',                    FALSE),
    ('VOLTAGE_SAG',  'Caida de tension',                                FALSE),
    ('OVERLOAD',     'Sobrecarga del transformador (solo macromedidor)', TRUE),
    ('TAMPER_ALARM', 'Manipulacion del medidor (posible hurto)',        TRUE),
    ('LAST_GASP',    'Ultimo aviso antes de perder alimentacion',       TRUE);

CREATE TABLE lectura (
    meter_id        TEXT             NOT NULL,
    transformer_id  TEXT             NOT NULL,
    ts              TIMESTAMPTZ      NOT NULL,
    voltage_rms     DOUBLE PRECISION NOT NULL,
    active_power    DOUBLE PRECISION NOT NULL,
    cumulative_kwh  DOUBLE PRECISION NOT NULL,
    event_code      TEXT             NOT NULL,
    PRIMARY KEY (meter_id, ts)
) PARTITION BY RANGE (ts);

CREATE TABLE lectura_2025_01 PARTITION OF lectura FOR VALUES FROM ('2025-01-01 00:00:00+00') TO ('2025-02-01 00:00:00+00');
CREATE TABLE lectura_2025_02 PARTITION OF lectura FOR VALUES FROM ('2025-02-01 00:00:00+00') TO ('2025-03-01 00:00:00+00');
CREATE TABLE lectura_2025_03 PARTITION OF lectura FOR VALUES FROM ('2025-03-01 00:00:00+00') TO ('2025-04-01 00:00:00+00');
CREATE TABLE lectura_2025_04 PARTITION OF lectura FOR VALUES FROM ('2025-04-01 00:00:00+00') TO ('2025-05-01 00:00:00+00');
CREATE TABLE lectura_2025_05 PARTITION OF lectura FOR VALUES FROM ('2025-05-01 00:00:00+00') TO ('2025-06-01 00:00:00+00');
CREATE TABLE lectura_2025_06 PARTITION OF lectura FOR VALUES FROM ('2025-06-01 00:00:00+00') TO ('2025-07-01 00:00:00+00');
CREATE TABLE lectura_2025_07 PARTITION OF lectura FOR VALUES FROM ('2025-07-01 00:00:00+00') TO ('2025-08-01 00:00:00+00');
CREATE TABLE lectura_2025_08 PARTITION OF lectura FOR VALUES FROM ('2025-08-01 00:00:00+00') TO ('2025-09-01 00:00:00+00');
CREATE TABLE lectura_2025_09 PARTITION OF lectura FOR VALUES FROM ('2025-09-01 00:00:00+00') TO ('2025-10-01 00:00:00+00');
CREATE TABLE lectura_2025_10 PARTITION OF lectura FOR VALUES FROM ('2025-10-01 00:00:00+00') TO ('2025-11-01 00:00:00+00');
CREATE TABLE lectura_2025_11 PARTITION OF lectura FOR VALUES FROM ('2025-11-01 00:00:00+00') TO ('2025-12-01 00:00:00+00');
CREATE TABLE lectura_2025_12 PARTITION OF lectura FOR VALUES FROM ('2025-12-01 00:00:00+00') TO ('2026-01-01 00:00:00+00');

CREATE TABLE lectura_fuera_de_rango PARTITION OF lectura DEFAULT;

CREATE TABLE lectura_descartada (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id       TEXT        NOT NULL,
    ts             TEXT        NOT NULL,
    motivo         TEXT        NOT NULL,
    payload        JSONB       NOT NULL,
    descartado_en  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE evento (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id        TEXT        NOT NULL,
    transformer_id  TEXT        NOT NULL REFERENCES transformador (id),
    ts              TIMESTAMPTZ NOT NULL,
    event_code      TEXT        NOT NULL REFERENCES catalogo_evento (codigo),
    origen          TEXT        NOT NULL CHECK (origen IN ('TELEMETRIA', 'TERMINAL', 'CUADRILLA')),
    descripcion     TEXT,
    CONSTRAINT evento_no_normal CHECK (event_code <> 'NORMAL'),
    CONSTRAINT evento_unico UNIQUE (meter_id, ts, event_code, origen)
);

CREATE INDEX evento_por_transformador ON evento (transformer_id, ts);

CREATE TABLE estado_red (
    entidad_tipo  TEXT        NOT NULL CHECK (entidad_tipo IN ('MEDIDOR', 'TRANSFORMADOR', 'CIRCUITO')),
    entidad_id    TEXT        NOT NULL,
    estado        TEXT        NOT NULL CHECK (estado IN ('NORMAL', 'ALERTA', 'CRITICO')),
    ultimo_ts     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (entidad_tipo, entidad_id)
);

CREATE TABLE alarma (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id        TEXT        NOT NULL,
    transformer_id  TEXT        NOT NULL REFERENCES transformador (id),
    ts              TIMESTAMPTZ NOT NULL,
    event_code      TEXT        NOT NULL REFERENCES catalogo_evento (codigo),
    estado          TEXT        NOT NULL DEFAULT 'NUEVA' CHECK (estado IN ('NUEVA', 'ATENDIDA', 'NORMALIZADA')),
    atendida_por    TEXT,
    atendida_en     TIMESTAMPTZ,
    normalizada_en  TIMESTAMPTZ,
    creada_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT alarma_atencion_coherente CHECK (
        (estado = 'NUEVA'       AND atendida_por IS NULL     AND atendida_en IS NULL     AND normalizada_en IS NULL) OR
        (estado = 'ATENDIDA'    AND atendida_por IS NOT NULL AND atendida_en IS NOT NULL AND normalizada_en IS NULL) OR
        (estado = 'NORMALIZADA' AND atendida_por IS NOT NULL AND atendida_en IS NOT NULL AND normalizada_en IS NOT NULL)),
    CONSTRAINT alarma_unica UNIQUE (meter_id, ts, event_code)
);

CREATE INDEX alarma_nuevas ON alarma (creada_en) WHERE estado = 'NUEVA';

CREATE TABLE outbox_critico (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    meter_id    TEXT        NOT NULL,
    ts          TIMESTAMPTZ NOT NULL,
    event_code  TEXT        NOT NULL,
    payload     JSONB       NOT NULL,
    estado      TEXT        NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE', 'CONFIRMADO')),
    intentos    INTEGER     NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    creado_en   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT outbox_unico UNIQUE (meter_id, ts, event_code)
);

CREATE INDEX outbox_pendientes ON outbox_critico (creado_en) WHERE estado = 'PENDIENTE';

CREATE TABLE inbox_critico (
    meter_id     TEXT        NOT NULL,
    ts           TIMESTAMPTZ NOT NULL,
    event_code   TEXT        NOT NULL,
    recibido_en  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (meter_id, ts, event_code)
);

CREATE TABLE carga_historica (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    archivo            TEXT        NOT NULL,
    mes                SMALLINT    CHECK (mes BETWEEN 1 AND 12),
    estado             TEXT        NOT NULL DEFAULT 'EN_CURSO'
                                   CHECK (estado IN ('EN_CURSO', 'COMPLETADA', 'FALLIDA')),
    filas_ok           BIGINT      NOT NULL DEFAULT 0 CHECK (filas_ok >= 0),
    filas_descartadas  BIGINT      NOT NULL DEFAULT 0 CHECK (filas_descartadas >= 0),
    inicio             TIMESTAMPTZ NOT NULL DEFAULT now(),
    fin                TIMESTAMPTZ,
    CONSTRAINT carga_fin_coherente CHECK ((estado = 'EN_CURSO') = (fin IS NULL)),
    CONSTRAINT carga_fin_posterior CHECK (fin IS NULL OR fin >= inicio)
);

CREATE TABLE rol (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z_]*$'),
    descripcion  TEXT NOT NULL
);

INSERT INTO rol (codigo, descripcion) VALUES
    ('ADMIN',    'Administra usuarios, roles, catalogo, zonas y cargas'),
    ('OPERADOR', 'Monitorea y atiende alarmas de sus zonas asignadas'),
    ('ANALISTA', 'Ejecuta y consulta el balance de energia');

CREATE TABLE usuario (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre             TEXT        NOT NULL UNIQUE,
    hash_clave         TEXT        NOT NULL CHECK (hash_clave ~ '^\$2[aby]\$\d{2}\$.{53}$'),
    rol                TEXT        NOT NULL REFERENCES rol (codigo),
    activo             BOOLEAN     NOT NULL DEFAULT TRUE,
    intentos_fallidos  SMALLINT    NOT NULL DEFAULT 0 CHECK (intentos_fallidos BETWEEN 0 AND 5),
    bloqueado_en       TIMESTAMPTZ
);

CREATE TABLE permiso (
    codigo       TEXT PRIMARY KEY CHECK (codigo ~ '^[A-Z][A-Z_]*$'),
    descripcion  TEXT NOT NULL
);

INSERT INTO permiso (codigo, descripcion) VALUES
    ('ALARMAS_CONSULTAR',      'GET /api/alarmas y /api/alarmas/stream'),
    ('ALARMAS_ATENDER',        'PATCH /api/alarmas/{id}'),
    ('ESTADO_RED_CONSULTAR',   'GET /api/estado, /api/mapa/transformadores, /api/zonas/asignadas, /api/circuitos/{id}'),
    ('ASIGNACION_CONSULTAR',   'GET /api/asignaciones/mia'),
    ('ASIGNACION_ADMINISTRAR', 'PUT /api/asignaciones'),
    ('USUARIOS_ADMINISTRAR',   '/api/usuarios, /api/roles, /api/permisos'),
    ('CATALOGO_ADMINISTRAR',   '/api/catalogo-eventos'),
    ('CARGAS_EJECUTAR',        '/api/admin/carga/listado-red y /api/admin/carga/historicos'),
    ('LECTURAS_CONSULTAR',     'GET /api/transformadores/{id}/lecturas'),
    ('BALANCE_EJECUTAR',       'POST /api/balance/ejecutar'),
    ('BALANCE_CONSULTAR',      'GET /api/balance/resultados');

CREATE TABLE rol_permiso (
    rol      TEXT NOT NULL REFERENCES rol (codigo) ON DELETE CASCADE,
    permiso  TEXT NOT NULL REFERENCES permiso (codigo) ON DELETE CASCADE,
    PRIMARY KEY (rol, permiso)
);

INSERT INTO rol_permiso (rol, permiso) VALUES
    ('OPERADOR', 'ALARMAS_CONSULTAR'),
    ('OPERADOR', 'ALARMAS_ATENDER'),
    ('OPERADOR', 'ESTADO_RED_CONSULTAR'),
    ('OPERADOR', 'ASIGNACION_CONSULTAR'),
    ('ADMIN',    'ASIGNACION_ADMINISTRAR'),
    ('ADMIN',    'USUARIOS_ADMINISTRAR'),
    ('ADMIN',    'CATALOGO_ADMINISTRAR'),
    ('ADMIN',    'CARGAS_EJECUTAR'),
    ('ANALISTA', 'LECTURAS_CONSULTAR'),
    ('ANALISTA', 'BALANCE_EJECUTAR'),
    ('ANALISTA', 'BALANCE_CONSULTAR');

CREATE TABLE asignacion_zona (
    usuario_id   BIGINT NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
    circuito_id  TEXT   NOT NULL REFERENCES circuito (id),
    zona         TEXT   NOT NULL,
    PRIMARY KEY (usuario_id, circuito_id)
);

CREATE INDEX asignacion_por_circuito ON asignacion_zona (circuito_id);

CREATE TABLE balance_mensual (
    transformer_id     TEXT             NOT NULL REFERENCES transformador (id),
    mes                SMALLINT         NOT NULL CHECK (mes BETWEEN 1 AND 12),
    energia_macro      DOUBLE PRECISION NOT NULL,
    energia_medidores  DOUBLE PRECISION NOT NULL,
    perdida_kwh        DOUBLE PRECISION NOT NULL,
    perdida_pct        DOUBLE PRECISION NOT NULL,
    clase              TEXT             NOT NULL CHECK (clase IN ('NORMAL', 'ALTO_RIESGO')),
    calculado_en       TIMESTAMPTZ      NOT NULL DEFAULT now(),
    PRIMARY KEY (transformer_id, mes)
);

CREATE TABLE balance_circuito_mensual (
    circuito_id        TEXT             NOT NULL REFERENCES circuito (id),
    mes                SMALLINT         NOT NULL CHECK (mes BETWEEN 1 AND 12),
    energia_macro      DOUBLE PRECISION NOT NULL,
    energia_medidores  DOUBLE PRECISION NOT NULL,
    perdida_kwh        DOUBLE PRECISION NOT NULL,
    perdida_pct        DOUBLE PRECISION NOT NULL,
    clase              TEXT             NOT NULL CHECK (clase IN ('NORMAL', 'ALTO_RIESGO')),
    calculado_en       TIMESTAMPTZ      NOT NULL DEFAULT now(),
    PRIMARY KEY (circuito_id, mes)
);

CREATE TABLE hallazgo_critico (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entidad_tipo        TEXT        NOT NULL CHECK (entidad_tipo IN ('TRANSFORMADOR', 'CIRCUITO')),
    entidad_id          TEXT        NOT NULL,
    mes_inicio          SMALLINT    NOT NULL CHECK (mes_inicio BETWEEN 1 AND 12),
    mes_fin             SMALLINT    NOT NULL CHECK (mes_fin BETWEEN 1 AND 12),
    meses_consecutivos  SMALLINT    GENERATED ALWAYS AS (mes_fin - mes_inicio + 1) STORED,
    perdida_pct_media   DOUBLE PRECISION,
    detectado_en        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT hallazgo_racha_minima CHECK (mes_fin - mes_inicio + 1 >= 3),
    CONSTRAINT hallazgo_unico UNIQUE (entidad_tipo, entidad_id, mes_inicio)
);
