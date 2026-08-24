package com.jgc.reportes.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import javax.sql.DataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Genera el PDF y mide cuanto tarda cada fase por separado.
 *
 * Separar compilacion, llenado y exportacion es lo que permite demostrar
 * DONDE esta el costo. Sin esa separacion uno solo ve "el reporte tarda 30
 * segundos" y suele culpar a la consulta SQL, que muchas veces no es el
 * problema principal.
 */
@Service
public class GeneradorReportes {

    private static final Logger log = LoggerFactory.getLogger(GeneradorReportes.class);

    private final CompiladorPlantillas compilador;
    private final DataSource dataSource;

    public GeneradorReportes(CompiladorPlantillas compilador, DataSource dataSource) {
        this.compilador = compilador;
        this.dataSource = dataSource;
    }

    public ResultadoReporte generar(String plantilla, Map<String, Object> parametros) {

        // --- Fase 1: obtener la plantilla compilada ---
        long t0 = System.nanoTime();
        JasperReport reporte = compilador.obtener(plantilla);
        long msCompilacion = msDesde(t0);

        // --- Fase 2: llenar con los datos ---
        long t1 = System.nanoTime();
        JasperPrint impresion;
        try (Connection conn = dataSource.getConnection()) {
            Map<String, Object> params = new HashMap<>(parametros);
            impresion = JasperFillManager.fillReport(reporte, params, conn);
        } catch (SQLException | JRException e) {
            throw new GeneracionFallidaException(plantilla, e);
        }
        long msLlenado = msDesde(t1);

        // --- Fase 3: exportar a PDF ---
        long t2 = System.nanoTime();
        byte[] pdf;
        try {
            pdf = JasperExportManager.exportReportToPdf(impresion);
        } catch (JRException e) {
            throw new GeneracionFallidaException(plantilla, e);
        }
        long msExportacion = msDesde(t2);

        var resultado = new ResultadoReporte(
                pdf, msCompilacion, msLlenado, msExportacion,
                impresion.getPages().size(), compilador.estaPrecompilando());

        log.info("Reporte {} -> compilacion {} ms | llenado {} ms | export {} ms | total {} ms",
                plantilla, msCompilacion, msLlenado, msExportacion, resultado.msTotal());

        return resultado;
    }

    private long msDesde(long inicioNanos) {
        return (System.nanoTime() - inicioNanos) / 1_000_000;
    }

    public record ResultadoReporte(
            byte[] pdf,
            long msCompilacion,
            long msLlenado,
            long msExportacion,
            int paginas,
            boolean precompilado) {

        public long msTotal() {
            return msCompilacion + msLlenado + msExportacion;
        }
    }

    public static class GeneracionFallidaException extends RuntimeException {
        public GeneracionFallidaException(String plantilla, Throwable causa) {
            super("No se pudo generar el reporte " + plantilla, causa);
        }
    }
}
