CREATE TABLE venta (
    id            BIGSERIAL      PRIMARY KEY,
    numero        VARCHAR(30)    NOT NULL,
    fecha         DATE           NOT NULL,
    cliente       VARCHAR(150)   NOT NULL,
    producto      VARCHAR(150)   NOT NULL,
    cantidad      INTEGER        NOT NULL,
    precio_unit   NUMERIC(12, 2) NOT NULL,
    total         NUMERIC(14, 2) NOT NULL,
    sucursal      VARCHAR(80)    NOT NULL,
    vendedor      VARCHAR(120)   NOT NULL
);

-- Sin estos indices, el reporte hace un seq scan sobre toda la tabla y el
-- tiempo de consulta enmascara el efecto de la precompilacion.
CREATE INDEX idx_venta_fecha    ON venta (fecha);
CREATE INDEX idx_venta_sucursal ON venta (sucursal);
