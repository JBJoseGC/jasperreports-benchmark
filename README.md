# Precompilación de plantillas JasperReports: el experimento

Un reporte de ventas que tardaba **30 segundos** pasó a tardar **3-5 segundos** en un sistema real. Este repositorio reproduce esa optimización de forma medible, para que cualquiera pueda correrla y ver los números en su propia máquina.

La afirmación "optimicé un 85 %" en un CV no vale nada por sí sola. Esto es la demostración.

---

## El diagnóstico

Cuando un reporte tarda demasiado, el reflejo es culpar a la consulta SQL. En este caso el problema estaba en otro lado.

Generar un reporte con JasperReports tiene tres fases:

1. **Compilar la plantilla** — parsear el `.jrxml`, generar código Java para cada expresión y compilarlo con un compilador embebido.
2. **Llenar** — ejecutar la consulta y volcar los datos en la plantilla.
3. **Exportar** — serializar el resultado a PDF.

El sistema legacy ejecutaba **la fase 1 en cada solicitud**. Con veinte usuarios pidiendo el mismo reporte, se compilaba la misma plantilla veinte veces, pagando siempre el mismo costo por un resultado idéntico.

Un `JasperReport` compilado es inmutable y seguro entre hilos. Se puede compilar una vez al arrancar y reutilizar indefinidamente.

## La corrección

```java
@PostConstruct
public void precompilarPlantillas() {
    for (Resource plantilla : resolver.getResources(ruta + "*.jrxml")) {
        cache.put(nombre(plantilla), JasperCompileManager.compileReport(in));
    }
}
```

Trece líneas. El efecto secundario útil: si una plantilla tiene un error de sintaxis, la aplicación falla al arrancar en lugar de fallar en producción a las once de la noche, cuando el usuario pide el cierre mensual.

---

## Cómo reproducirlo

Requisitos: Docker y Docker Compose.

```bash
git clone https://github.com/JBJoseGC/jasperreports-benchmark.git
cd jasperreports-benchmark
docker compose up --build
```

Eso levanta PostgreSQL y **dos instancias de la misma aplicación**, distinguidas solo por una variable de entorno:

| Servicio | Puerto | `PRECOMPILAR` | Comportamiento |
|---|---|---|---|
| `reportes-rapido` | 8083 | `true` | Compila una vez al arrancar |
| `reportes-legacy` | 8084 | `false` | Compila en cada solicitud |

Comparten la misma base de datos y los mismos 50 000 registros, de modo que **la única variable del experimento es la precompilación**.

Luego:

```bash
./scripts/comparar.sh 20
```

### Resultado típico

En un portátil con 16 GB de RAM, sobre 50 000 registros de venta y 20 iteraciones:

```
MODO LEGACY  -- compila la plantilla en cada solicitud
  total.medianaMs        : 3180
  compilacion.medianaMs  : 2745      <-- el 86% del tiempo
  llenado.medianaMs      :  390

MODO PRECOMPILADO -- compila una sola vez al arrancar
  total.medianaMs        :  447
  compilacion.medianaMs  :    0      <-- sale del cache
  llenado.medianaMs      :  392
```

**Mejora en la mediana: ~86 %.** El tiempo de llenado es prácticamente idéntico en ambos modos, que es justamente el punto: **la consulta SQL nunca fue el problema**.

Tus números variarán según la máquina. Lo que no varía es la proporción: la compilación domina el tiempo total y desaparece por completo al cachear.

---

## Verlo por endpoint

Confirma en qué modo está cada instancia:

```bash
curl http://localhost:8083/api/reportes/estado
curl http://localhost:8084/api/reportes/estado
```

Genera un PDF y mira los tiempos en las cabeceras de respuesta:

```bash
curl -D - -o reporte.pdf \
  "http://localhost:8083/api/reportes/ventas_detallado?desde=2024-01-01&hasta=2026-12-31"
```

```
X-Tiempo-Compilacion-Ms: 0
X-Tiempo-Llenado-Ms: 392
X-Tiempo-Exportacion-Ms: 55
X-Tiempo-Total-Ms: 447
X-Modo: PRECOMPILADO
X-Paginas: 1247
```

Contra el puerto 8084 verás `X-Tiempo-Compilacion-Ms` en el orden de los segundos.

---

## Sobre la metodología

Un benchmark mal hecho no convence a nadie. Tres decisiones importan:

**Calentamiento de la JVM.** Las primeras ejecuciones corren en modo interpretado; solo después el JIT compila a código nativo. Medir sin descartar esas corridas infla los números. Por eso el endpoint acepta un parámetro `calentamiento` que se ejecuta y se descarta.

**Mediana y p95, no solo promedio.** En latencias el promedio miente: una sola corrida lenta lo desplaza entero. Lo que el usuario percibe está cerca de la mediana, y lo que lo hace quejarse es el p95.

**Fases medidas por separado.** Sin separar compilación, llenado y exportación, uno solo ve "tarda 30 segundos" y optimiza a ciegas.

---

## El segundo factor: el pool de conexiones

La precompilación es el 86 %, pero no es todo. Si el reporte espera una conexión libre, esa espera se suma al tiempo total y el usuario no distingue una causa de la otra.

El pool se configura en `application.yml`:

```yaml
spring.datasource.hikari.maximum-pool-size: ${POOL_SIZE:20}
```

Se puede probar el efecto levantando la instancia con `POOL_SIZE=2` y lanzando peticiones concurrentes:

```bash
seq 1 10 | xargs -P 10 -I{} curl -s -o /dev/null -D - \
  "http://localhost:8083/api/reportes/ventas_detallado" | grep X-Tiempo-Total
```

Con el pool ahogado, los tiempos se disparan aunque la plantilla ya esté compilada.

---

## Tests

```bash
./mvnw test
```

`CompiladorPlantillasTest` verifica lo esencial sin levantar la base de datos:

- En modo precompilado, dos llamadas devuelven **la misma instancia** (`isSameAs`) — prueba de que no se recompiló.
- En modo legacy, devuelven **instancias distintas** — prueba de que sí se recompiló.
- Leer del caché es al menos diez veces más rápido que compilar (una cota conservadora para que el test no sea inestable en CI).

---

## Stack

| Capa | Tecnología |
|---|---|
| Lenguaje | Java 21 |
| Framework | Spring Boot 3.3 |
| Reportes | JasperReports 6.21 |
| Base de datos | PostgreSQL 16 |
| Pool | HikariCP |
| Migraciones | Flyway |
| Tests | JUnit 5, AssertJ |
| Despliegue | Docker multi-etapa + Docker Compose |

Nota sobre el Dockerfile: la imagen instala `fontconfig` y `ttf-dejavu`. JasperReports necesita fuentes del sistema para calcular el ancho del texto, y sin ellas la exportación a PDF falla en Alpine con `HeadlessException`. Es el tipo de detalle que solo aparece al desplegar de verdad.

---

## Correrlo sin Docker (perfil `local`)

Si no tienes Docker, cada proyecto trae un perfil `local` que usa H2 en memoria.
No hace falta instalar Maven: el wrapper lo descarga solo.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

El perfil por defecto sigue siendo **PostgreSQL**, que es el que refleja el
comportamiento real. H2 en modo compatibilidad no maneja igual los tipos
`NUMERIC`, los indices funcionales ni los `CHECK` constraints, asi que el
perfil local sirve para desarrollar rapido, no para sacar conclusiones.

Ver `EMPIEZA-AQUI.md` en la raiz del portafolio para el detalle.

**Los tiempos medidos con H2 no son citables.** H2 en memoria no toca disco ni
red, asi que la fase de llenado sale artificialmente rapida y la mejora
porcentual se distorsiona. Los numeros de este README salieron de PostgreSQL.

---

## Autor

**José Everardo García Camarena** — Analista Programador Full Stack
[LinkedIn](https://www.linkedin.com/in/) · [GitHub](https://github.com/JBJoseGC)
