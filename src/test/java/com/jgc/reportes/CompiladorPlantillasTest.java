package com.jgc.reportes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jgc.reportes.service.CompiladorPlantillas;
import net.sf.jasperreports.engine.JasperReport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifica el comportamiento del cache sin levantar Spring completo ni
 * conectarse a PostgreSQL: solo se compila la plantilla del classpath.
 */
class CompiladorPlantillasTest {

    private static final String RUTA = "classpath:reportes/";

    @Test
    @DisplayName("En modo precompilado, carga las plantillas al arrancar")
    void precompilaAlArrancar() {
        var compilador = new CompiladorPlantillas(true, RUTA);
        compilador.precompilarPlantillas();

        assertThat(compilador.estaPrecompilando()).isTrue();
        assertThat(compilador.plantillasEnCache()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("En modo precompilado, devuelve siempre la MISMA instancia")
    void devuelveLaMismaInstancia() {
        var compilador = new CompiladorPlantillas(true, RUTA);
        compilador.precompilarPlantillas();

        JasperReport primera = compilador.obtener("ventas_detallado");
        JasperReport segunda = compilador.obtener("ventas_detallado");

        // Misma referencia: no se recompilo. Esta es la esencia del ahorro.
        assertThat(primera).isSameAs(segunda);
    }

    @Test
    @DisplayName("En modo legacy, devuelve una instancia NUEVA en cada llamada")
    void modoLegacyRecompila() {
        var compilador = new CompiladorPlantillas(false, RUTA);
        compilador.precompilarPlantillas(); // no hace nada en modo legacy

        assertThat(compilador.plantillasEnCache()).isZero();

        JasperReport primera = compilador.obtener("ventas_detallado");
        JasperReport segunda = compilador.obtener("ventas_detallado");

        // Instancias distintas: se pago el costo de compilar dos veces.
        assertThat(primera).isNotSameAs(segunda);
    }

    @Test
    @DisplayName("Compilar cuesta un tiempo medible; leer del cache no")
    void elCacheEsOrdenesDeMagnitudMasRapido() {
        var legacy = new CompiladorPlantillas(false, RUTA);
        var rapido = new CompiladorPlantillas(true, RUTA);
        rapido.precompilarPlantillas();

        // Calentamiento de la JVM para que la medicion sea honesta.
        legacy.obtener("ventas_detallado");
        rapido.obtener("ventas_detallado");

        long inicioLegacy = System.nanoTime();
        legacy.obtener("ventas_detallado");
        long nanosLegacy = System.nanoTime() - inicioLegacy;

        long inicioRapido = System.nanoTime();
        rapido.obtener("ventas_detallado");
        long nanosRapido = System.nanoTime() - inicioRapido;

        // Leer de un ConcurrentHashMap son nanosegundos; compilar son
        // decenas o cientos de milisegundos. El margen es enorme, asi que
        // se afirma algo conservador para que el test no sea inestable.
        assertThat(nanosRapido).isLessThan(nanosLegacy / 10);
    }

    @Test
    @DisplayName("Una plantilla inexistente falla con un error claro")
    void plantillaInexistente() {
        var compilador = new CompiladorPlantillas(true, RUTA);
        compilador.precompilarPlantillas();

        assertThatThrownBy(() -> compilador.obtener("no_existe"))
                .isInstanceOf(CompiladorPlantillas.PlantillaNoEncontradaException.class)
                .hasMessageContaining("no_existe");
    }
}
