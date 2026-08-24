package com.jgc.reportes.web;

import com.jgc.reportes.service.BenchmarkService;
import com.jgc.reportes.service.CompiladorPlantillas;
import com.jgc.reportes.service.GeneradorReportes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reportes")
@Validated
@Tag(name = "Reportes", description = "Generacion de PDF y medicion de tiempos")
public class ReporteController {

    private final GeneradorReportes generador;
    private final BenchmarkService benchmark;
    private final CompiladorPlantillas compilador;

    public ReporteController(GeneradorReportes generador,
                             BenchmarkService benchmark,
                             CompiladorPlantillas compilador) {
        this.generador = generador;
        this.benchmark = benchmark;
        this.compilador = compilador;
    }

    @GetMapping("/estado")
    @Operation(summary = "Indica en que modo esta corriendo la aplicacion")
    public Map<String, Object> estado() {
        return Map.of(
                "modo", compilador.estaPrecompilando()
                        ? "PRECOMPILADO" : "LEGACY (compila en cada request)",
                "plantillasEnCache", compilador.plantillasEnCache());
    }

    @GetMapping(value = "/{plantilla}", produces = MediaType.APPLICATION_PDF_VALUE)
    @Operation(summary = "Genera el reporte y devuelve el PDF")
    public ResponseEntity<byte[]> generar(
            @PathVariable String plantilla,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {

        LocalDate fechaDesde = desde != null ? desde : LocalDate.of(2024, 1, 1);
        LocalDate fechaHasta = hasta != null ? hasta : LocalDate.of(2026, 12, 31);

        var resultado = generador.generar(plantilla, Map.of(
                "FECHA_DESDE", Date.valueOf(fechaDesde),
                "FECHA_HASTA", Date.valueOf(fechaHasta)));

        // Los tiempos van en cabeceras para poder medirlos con curl -I
        // sin descargar el PDF completo.
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.add(HttpHeaders.CONTENT_DISPOSITION,
                "inline; filename=\"" + plantilla + ".pdf\"");
        headers.add("X-Tiempo-Compilacion-Ms", String.valueOf(resultado.msCompilacion()));
        headers.add("X-Tiempo-Llenado-Ms", String.valueOf(resultado.msLlenado()));
        headers.add("X-Tiempo-Exportacion-Ms", String.valueOf(resultado.msExportacion()));
        headers.add("X-Tiempo-Total-Ms", String.valueOf(resultado.msTotal()));
        headers.add("X-Modo", resultado.precompilado() ? "PRECOMPILADO" : "LEGACY");
        headers.add("X-Paginas", String.valueOf(resultado.paginas()));

        return new ResponseEntity<>(resultado.pdf(), headers, org.springframework.http.HttpStatus.OK);
    }

    @PostMapping("/benchmark/{plantilla}")
    @Operation(summary = "Ejecuta N iteraciones y devuelve mediana, promedio y p95")
    public BenchmarkService.ResultadoBenchmark benchmark(
            @PathVariable String plantilla,
            @RequestParam(defaultValue = "20") @Min(1) @Max(200) int iteraciones,
            @RequestParam(defaultValue = "3") @Min(0) @Max(20) int calentamiento) {

        return benchmark.ejecutar(plantilla, iteraciones, calentamiento);
    }
}
