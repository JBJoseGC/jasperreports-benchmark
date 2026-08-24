package com.jgc.reportes.service;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.JRException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * El nucleo del experimento.
 *
 * Compilar un .jrxml significa parsear el XML, generar codigo Java para cada
 * expresion de la plantilla y compilarlo con un compilador embebido. Es una
 * operacion cara: cientos de milisegundos para una plantilla con varias
 * bandas y subtotales.
 *
 * El sistema legacy hacia eso EN CADA SOLICITUD. Con veinte usuarios pidiendo
 * reportes, se compilaba la misma plantilla veinte veces por minuto, pagando
 * siempre el mismo costo.
 *
 * La plantilla compilada (JasperReport) es inmutable y reutilizable entre
 * hilos, asi que se puede compilar una sola vez al arrancar y cachear.
 *
 * El flag app.reportes.precompilar permite alternar entre los dos modos y
 * medir la diferencia sin cambiar el codigo.
 */
@Component
public class CompiladorPlantillas {

    private static final Logger log = LoggerFactory.getLogger(CompiladorPlantillas.class);

    private final boolean precompilar;
    private final String rutaPlantillas;

    /**
     * ConcurrentHashMap y no HashMap: varios hilos de Tomcat leen este cache
     * en simultaneo. Un HashMap podria corromperse durante un resize.
     */
    private final Map<String, JasperReport> cache = new ConcurrentHashMap<>();

    public CompiladorPlantillas(
            @Value("${app.reportes.precompilar}") boolean precompilar,
            @Value("${app.reportes.ruta-plantillas}") String rutaPlantillas) {
        this.precompilar = precompilar;
        this.rutaPlantillas = rutaPlantillas;
    }

    /**
     * Se ejecuta al arrancar la aplicacion. Compila todas las plantillas del
     * classpath de una vez, de modo que la primera solicitud del usuario ya
     * encuentre todo listo.
     *
     * Detalle importante: si una plantilla tiene un error de sintaxis, esto
     * falla en el arranque y no en produccion a las 11 de la noche cuando el
     * usuario pide el reporte de cierre.
     */
    @PostConstruct
    public void precompilarPlantillas() {
        if (!precompilar) {
            log.warn("MODO LEGACY ACTIVO: cada solicitud recompilara la plantilla");
            return;
        }

        long inicio = System.nanoTime();
        int compiladas = 0;

        try {
            var resolver = new PathMatchingResourcePatternResolver();
            Resource[] plantillas = resolver.getResources(rutaPlantillas + "*.jrxml");

            for (Resource plantilla : plantillas) {
                String nombre = quitarExtension(plantilla.getFilename());
                cache.put(nombre, compilar(plantilla));
                compiladas++;
            }

        } catch (IOException e) {
            throw new IllegalStateException("No se pudieron leer las plantillas", e);
        }

        long ms = (System.nanoTime() - inicio) / 1_000_000;
        log.info("Precompiladas {} plantillas en {} ms. Este costo se paga UNA vez.",
                compiladas, ms);
    }

    /**
     * Devuelve la plantilla lista para llenar.
     *
     * En modo precompilado sale del cache en microsegundos. En modo legacy
     * se compila de nuevo, que es exactamente lo que se quiere medir.
     */
    public JasperReport obtener(String nombre) {
        if (precompilar) {
            JasperReport reporte = cache.get(nombre);
            if (reporte == null) {
                throw new PlantillaNoEncontradaException(nombre);
            }
            return reporte;
        }

        return compilarBajoDemanda(nombre);
    }

    private JasperReport compilarBajoDemanda(String nombre) {
        var resolver = new PathMatchingResourcePatternResolver();
        Resource plantilla = resolver.getResource(rutaPlantillas + nombre + ".jrxml");

        if (!plantilla.exists()) {
            throw new PlantillaNoEncontradaException(nombre);
        }

        return compilar(plantilla);
    }

    private JasperReport compilar(Resource plantilla) {
        try (InputStream in = plantilla.getInputStream()) {
            return JasperCompileManager.compileReport(in);
        } catch (IOException | JRException e) {
            throw new IllegalStateException(
                    "Error compilando la plantilla " + plantilla.getFilename(), e);
        }
    }

    private String quitarExtension(String nombreArchivo) {
        if (nombreArchivo == null) {
            return "";
        }
        int punto = nombreArchivo.lastIndexOf('.');
        return punto >= 0 ? nombreArchivo.substring(0, punto) : nombreArchivo;
    }

    public boolean estaPrecompilando() {
        return precompilar;
    }

    public int plantillasEnCache() {
        return cache.size();
    }

    public static class PlantillaNoEncontradaException extends RuntimeException {
        public PlantillaNoEncontradaException(String nombre) {
            super("No existe la plantilla " + nombre);
        }
    }
}
