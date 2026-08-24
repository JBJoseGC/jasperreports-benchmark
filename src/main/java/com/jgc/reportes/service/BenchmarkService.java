package com.jgc.reportes.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Ejecuta el reporte N veces y devuelve estadisticas.
 *
 * Se reportan mediana y percentil 95, no solo el promedio. En latencias, el
 * promedio miente: una sola corrida lenta lo desplaza entero. Lo que el
 * usuario percibe esta mas cerca de la mediana, y lo que hace que se queje
 * es el p95.
 */
@Service
public class BenchmarkService {

    private static final Logger log = LoggerFactory.getLogger(BenchmarkService.class);

    private final GeneradorReportes generador;

    public BenchmarkService(GeneradorReportes generador) {
        this.generador = generador;
    }

    public ResultadoBenchmark ejecutar(String plantilla, int iteraciones, int calentamiento) {

        Map<String, Object> parametros = Map.of(
                "FECHA_DESDE", java.sql.Date.valueOf(LocalDate.of(2024, 1, 1)),
                "FECHA_HASTA", java.sql.Date.valueOf(LocalDate.of(2026, 12, 31)));

        // Calentamiento: la JVM interpreta el bytecode las primeras veces y
        // solo despues lo compila a codigo nativo con JIT. Medir sin descartar
        // esas corridas infla los numeros y hace el benchmark poco creible.
        log.info("Calentando la JVM con {} iteraciones...", calentamiento);
        for (int i = 0; i < calentamiento; i++) {
            generador.generar(plantilla, parametros);
        }

        log.info("Midiendo {} iteraciones de {}...", iteraciones, plantilla);
        List<Long> totales = new ArrayList<>(iteraciones);
        List<Long> compilaciones = new ArrayList<>(iteraciones);
        List<Long> llenados = new ArrayList<>(iteraciones);

        boolean precompilado = false;
        int paginas = 0;

        for (int i = 0; i < iteraciones; i++) {
            var resultado = generador.generar(plantilla, parametros);
            totales.add(resultado.msTotal());
            compilaciones.add(resultado.msCompilacion());
            llenados.add(resultado.msLlenado());
            precompilado = resultado.precompilado();
            paginas = resultado.paginas();
        }

        return new ResultadoBenchmark(
                plantilla,
                precompilado ? "PRECOMPILADO" : "LEGACY (compila en cada request)",
                iteraciones,
                paginas,
                estadisticas(totales),
                estadisticas(compilaciones),
                estadisticas(llenados));
    }

    private Estadisticas estadisticas(List<Long> muestras) {
        List<Long> ordenadas = muestras.stream().sorted().toList();
        int n = ordenadas.size();

        long minimo = ordenadas.get(0);
        long maximo = ordenadas.get(n - 1);
        long mediana = ordenadas.get(n / 2);
        long p95 = ordenadas.get(Math.min(n - 1, (int) Math.ceil(n * 0.95) - 1));
        double promedio = muestras.stream().mapToLong(Long::longValue).average().orElse(0);

        return new Estadisticas(minimo, mediana, Math.round(promedio * 100) / 100.0, p95, maximo);
    }

    public record Estadisticas(long minMs, long medianaMs, double promedioMs,
                               long p95Ms, long maxMs) {
    }

    public record ResultadoBenchmark(
            String plantilla,
            String modo,
            int iteraciones,
            int paginas,
            Estadisticas total,
            Estadisticas compilacion,
            Estadisticas llenado) {
    }
}
