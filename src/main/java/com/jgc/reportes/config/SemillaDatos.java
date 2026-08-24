package com.jgc.reportes.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Genera datos de prueba al arrancar.
 *
 * Un benchmark sin volumen no dice nada: con 100 filas, cualquier reporte
 * sale rapido y la precompilacion parece irrelevante. Por defecto se cargan
 * 50 000 ventas para que el reporte tenga un tamanio comparable al de un
 * cierre mensual real.
 */
@Configuration
public class SemillaDatos {

    private static final Logger log = LoggerFactory.getLogger(SemillaDatos.class);

    private static final List<String> SUCURSALES = List.of(
            "LIMA CENTRO", "LIMA NORTE", "AREQUIPA", "TRUJILLO", "CHICLAYO", "CUSCO");

    private static final List<String> PRODUCTOS = List.of(
            "Laptop 14 pulgadas", "Monitor 24 pulgadas", "Teclado mecanico",
            "Mouse inalambrico", "Impresora laser", "Disco SSD 1TB",
            "Memoria RAM 16GB", "Router WiFi 6", "Webcam HD", "Audifonos con microfono");

    @Bean
    public ApplicationRunner cargarDatos(JdbcTemplate jdbc,
                                         @Value("${app.datos.filas-semilla}") int filas) {
        return args -> {
            Integer existentes = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM venta", Integer.class);

            if (existentes != null && existentes > 0) {
                log.info("La tabla venta ya tiene {} filas, no se recarga", existentes);
                return;
            }

            log.info("Generando {} ventas de prueba...", filas);
            long inicio = System.currentTimeMillis();

            var random = ThreadLocalRandom.current();
            int lote = 1000;

            for (int desde = 0; desde < filas; desde += lote) {
                int hasta = Math.min(desde + lote, filas);
                List<Object[]> batch = new java.util.ArrayList<>(hasta - desde);

                for (int i = desde; i < hasta; i++) {
                    String sucursal = SUCURSALES.get(random.nextInt(SUCURSALES.size()));
                    String producto = PRODUCTOS.get(random.nextInt(PRODUCTOS.size()));

                    int cantidad = random.nextInt(1, 25);
                    BigDecimal precio = BigDecimal.valueOf(random.nextDouble(50, 4500))
                            .setScale(2, RoundingMode.HALF_UP);
                    BigDecimal total = precio.multiply(BigDecimal.valueOf(cantidad))
                            .setScale(2, RoundingMode.HALF_UP);

                    LocalDate fecha = LocalDate.of(2024, 1, 1)
                            .plusDays(random.nextInt(0, 900));

                    batch.add(new Object[]{
                            "V-%08d".formatted(i),
                            Date.valueOf(fecha),
                            "CLIENTE %05d SAC".formatted(random.nextInt(1, 3000)),
                            producto,
                            cantidad,
                            precio,
                            total,
                            sucursal,
                            "VENDEDOR %03d".formatted(random.nextInt(1, 60))
                    });
                }

                jdbc.batchUpdate(
                        "INSERT INTO venta (numero, fecha, cliente, producto, cantidad, "
                        + "precio_unit, total, sucursal, vendedor) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        batch);
            }

            long ms = System.currentTimeMillis() - inicio;
            log.info("{} ventas insertadas en {} ms", filas, ms);
        };
    }
}
