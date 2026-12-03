package com.alerta.sistema_alerta_inundaciones.alerta;

import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.ClienteApiGeoglows;
import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.LectorDatosIngresados;
import com.alerta.sistema_alerta_inundaciones.clima.DatosPrecipitacion;
import com.alerta.sistema_alerta_inundaciones.riesgo.DatosRiesgoTramo;
import com.alerta.sistema_alerta_inundaciones.riesgo.EvaluacionRiesgo;
import com.alerta.sistema_alerta_inundaciones.riesgo.EvaluadorRiesgo;
import com.alerta.sistema_alerta_inundaciones.riesgo.ProveedorDatosRiesgo;
import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioRepository;
import com.alerta.sistema_alerta_inundaciones.usuario.Usuario;
import com.alerta.sistema_alerta_inundaciones.usuario.UsuarioRioRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Servicio principal de alertas encargado de consultar el riesgo actual de ríos
 * y tramos, construir respuestas consolidadas para la API, gestionar historial,
 * suscripciones heredadas y simular escenarios de crecida.
 */
@Service
public class AlertaService {

    private final SuscripcionAlertaRepository suscripcionRepository;
    private final RioRepository rioRepository;
    private final ProveedorDatosRiesgo proveedorDatos;
    private final EvaluadorRiesgo evaluador;
    private final ClienteApiGeoglows clienteGeoglows;
    private final AlertaEventoRepository eventoRepository;
    private final UsuarioRioRepository usuarioRioRepository;

    /**
     * Crea el servicio de alertas con sus repositorios y proveedores de datos.
     *
     * @param suscripcionRepository repositorio de suscripciones heredadas por contacto
     * @param rioRepository repositorio de ríos registrados en el sistema
     * @param proveedorDatos proveedor consolidado de caudal y precipitación por tramo
     * @param evaluador evaluador de reglas de riesgo por caudal y lluvia
     * @param clienteGeoglows cliente directo de GEOGloWS usado para obtener umbrales en simulaciones
     * @param eventoRepository repositorio de eventos de alerta persistidos
     * @param usuarioRioRepository repositorio de seguimiento de ríos por usuario
     */
    public AlertaService(SuscripcionAlertaRepository suscripcionRepository,
                         RioRepository rioRepository,
                         ProveedorDatosRiesgo proveedorDatos,
                         EvaluadorRiesgo evaluador,
                         ClienteApiGeoglows clienteGeoglows,
                         AlertaEventoRepository eventoRepository,
                         UsuarioRioRepository usuarioRioRepository) {
        this.suscripcionRepository = suscripcionRepository;
        this.rioRepository = rioRepository;
        this.proveedorDatos = proveedorDatos;
        this.evaluador = evaluador;
        this.clienteGeoglows = clienteGeoglows;
        this.eventoRepository = eventoRepository;
        this.usuarioRioRepository = usuarioRioRepository;
    }

    /**
     * Consulta el pronóstico en GEOGloWS y la precipitación, evalúa el nivel de
     * riesgo y genera la respuesta consolidada. No crea eventos ni envía push:
     * eso corresponde al monitoreo programado o a una evaluación administrativa.
     *
     * @param reachId identificador del tramo en GEOGloWS
     * @param nombreRio nombre descriptivo opcional del tramo
     * @return estado consolidado de alerta y pronóstico del tramo
     * @throws IOException si ocurre un error de comunicación con GEOGloWS o respuesta inválida
     * @throws InterruptedException si el hilo es interrumpido durante la consulta externa
     */
    public AlertaRioDTO consultarAlertaTramo(long reachId, String nombreRio)
            throws IOException, InterruptedException {
        return consultarAlertaTramo(reachId, nombreRio, null);
    }

    /**
     * Igual que {@link #consultarAlertaTramo(long, String)}, pero calcula
     * {@code siguiendo} si la petición trae un usuario autenticado.
     *
     * @param reachId identificador del tramo en GEOGloWS
     * @param nombreRio nombre descriptivo opcional del tramo
     * @param usuario usuario autenticado opcional para resolver si sigue el río
     * @return estado consolidado de alerta y pronóstico del tramo
     * @throws IOException si ocurre un error de comunicación con GEOGloWS o respuesta inválida
     * @throws InterruptedException si el hilo es interrumpido durante la consulta externa
     */
    public AlertaRioDTO consultarAlertaTramo(long reachId, String nombreRio, Usuario usuario)
            throws IOException, InterruptedException {
        Optional<Rio> rio = rioRepository.findFirstByGeoglowsId(reachId);
        AlertaRioDTO dto = consultarInterno(
                reachId,
                nombreRio != null ? nombreRio : rio.map(Rio::getNombre).orElse("Tramo " + reachId),
                rio.map(Rio::getLatitud).orElse(null),
                rio.map(Rio::getLongitud).orElse(null)
        );
        rio.ifPresent(value -> {
            dto.setRioId(value.getId());
            dto.setSiguiendo(calcularSiguiendo(usuario, value.getId()));
        });
        return dto;
    }

    /**
     * Consulta la alerta utilizando el id de un Río guardado en PostgreSQL.
     *
     * @param rioId identificador del río en base de datos
     * @return estado consolidado de alerta y pronóstico del río
     * @throws IllegalArgumentException si el río no existe o no tiene {@code geoglowsId}
     * @throws IOException si ocurre un error de comunicación con GEOGloWS o respuesta inválida
     * @throws InterruptedException si el hilo es interrumpido durante la consulta externa
     */
    public AlertaRioDTO consultarAlertaPorRioId(Long rioId) throws IOException, InterruptedException {
        return consultarAlertaPorRioId(rioId, null);
    }

    /**
     * Consulta la alerta de un Río y marca si el usuario autenticado lo sigue.
     * Sin sesión, {@code siguiendo} queda en null.
     *
     * @param rioId identificador del río en base de datos
     * @param usuario usuario autenticado opcional
     * @return estado consolidado de alerta y pronóstico del río
     * @throws IllegalArgumentException si el río no existe o no tiene {@code geoglowsId}
     * @throws IOException si ocurre un error de comunicación con GEOGloWS o respuesta inválida
     * @throws InterruptedException si el hilo es interrumpido durante la consulta externa
     */
    public AlertaRioDTO consultarAlertaPorRioId(Long rioId, Usuario usuario)
            throws IOException, InterruptedException {
        Rio rio = rioRepository.findById(rioId)
                .orElseThrow(() -> new IllegalArgumentException("No se encontró el río con ID: " + rioId));
        if (rio.getGeoglowsId() == null) {
            throw new IllegalArgumentException("El río no tiene un reachId de GEOGloWS configurado.");
        }
        AlertaRioDTO dto = consultarInterno(rio.getGeoglowsId(), rio.getNombre(), rio.getLatitud(), rio.getLongitud());
        dto.setRioId(rioId);
        dto.setSiguiendo(calcularSiguiendo(usuario, rioId));
        return dto;
    }

    // Determina si el usuario autenticado sigue el río; devuelve null si no hay sesión.
    private Boolean calcularSiguiendo(Usuario usuario, Long rioId) {
        if (usuario == null || usuario.getId() == null || rioId == null) {
            return null;
        }
        return usuarioRioRepository.existsByUsuarioIdAndRioId(usuario.getId(), rioId);
    }

    // Obtiene datos reales, evalúa el riesgo y adjunta el último evento persistido del tramo.
    private AlertaRioDTO consultarInterno(long reachId, String nombreRio, Double latitud, Double longitud)
            throws IOException, InterruptedException {
        DatosRiesgoTramo datos = proveedorDatos.obtener(reachId, nombreRio, latitud, longitud);
        EvaluacionRiesgo evaluacion = evaluador.evaluar(datos);
        AlertaRioDTO dto = mapear(datos, evaluacion);
        if (clienteGeoglows != null) {
            clienteGeoglows.fechaDescargaPronostico(reachId).ifPresent(dto::setFechaDescargaCaudal);
        }
        eventoRepository.findTopByReachIdOrderByFechaCreacionDesc(reachId)
                .ifPresent(evento -> dto.setAlertaEventoId(evento.getId()));
        return dto;
    }

    // Transforma los datos brutos y la evaluación de riesgo en el contrato AlertaRioDTO.
    private AlertaRioDTO mapear(DatosRiesgoTramo datos, EvaluacionRiesgo evaluacion) {
        AlertaRioDTO dto = new AlertaRioDTO();
        dto.setReachId(evaluacion.reachId());
        dto.setNombreRio(evaluacion.nombreRio());
        dto.setNivelAlerta(evaluacion.nivel().name());
        dto.setCaudalActualOInicial(evaluacion.caudalActual());
        dto.setCaudalMaximoPronosticado(evaluacion.caudalMaximo());
        dto.setUmbralVigilancia(evaluacion.umbralVigilancia());
        dto.setUmbralAlerta(evaluacion.umbralAlerta());
        dto.setUmbralEmergencia(evaluacion.umbralEmergencia());
        dto.setMensaje(evaluacion.mensaje());
        dto.setEstadoDatos(evaluacion.estadoDatos().name());
        dto.setDatosConfiables(evaluacion.confiable());
        dto.setFechaEvaluacion(evaluacion.fechaEvaluacion());
        dto.setFechaEmisionCaudal(evaluacion.fechaEmisionCaudal());
        dto.setFechaActualizacionPrecipitacion(evaluacion.fechaDatosPrecipitacion());
        dto.setFuenteCaudal(evaluacion.fuenteCaudal());
        dto.setFuentePrecipitacion(evaluacion.fuentePrecipitacion());
        dto.setFuenteUmbrales(evaluacion.fuenteUmbrales());
        dto.setNivelRiesgoCaudal(evaluacion.nivelCaudal().name());
        dto.setNivelRiesgoLluvia(evaluacion.nivelLluvia().name());
        dto.setNivelRiesgoMedido(evaluacion.nivelMedido() != null ? evaluacion.nivelMedido().name() : null);
        dto.setCaudalMedido(evaluacion.caudalMedido());
        dto.setLluvia24hMm(evaluacion.lluvia24hMm());
        dto.setLluvia72hMm(evaluacion.lluvia72hMm());
        dto.setFactoresRiesgo(evaluacion.factores());
        dto.setAdvertencias(evaluacion.advertencias());
        dto.setRecomendaciones(recomendaciones(evaluacion));
        dto.setSimulacion(false);

        if (datos.precipitacion() != null && datos.precipitacion().disponible()) {
            dto.setMaxLluviaHorariaMm(datos.precipitacion().maxLluviaHorariaMm());
            dto.setPronosticoLluvia(datos.precipitacion().serie().stream()
                    .filter(p -> !p.fecha().isBefore(Instant.now().minusSeconds(3600)))
                    .map(p -> new AlertaRioDTO.PuntoLluviaDTO(p.fecha(), p.mm()))
                    .toList());
        }

        List<AlertaRioDTO.PuntoPronosticoDTO> puntos = new ArrayList<>();
        Map<LocalDate, List<Double>> valoresPorDia = new LinkedHashMap<>();
        ZoneId utc = ZoneId.of("UTC");
        for (DatosRiesgoTramo.PuntoCaudal punto : datos.pronostico()) {
            puntos.add(new AlertaRioDTO.PuntoPronosticoDTO(punto.fecha(), punto.caudal()));
            valoresPorDia.computeIfAbsent(punto.fecha().atZone(utc).toLocalDate(), k -> new ArrayList<>())
                    .add(punto.caudal());
        }
        dto.setPronostico(puntos);

        List<PronosticoDiaDTO> dias = new ArrayList<>();
        int numeroDia = 1;
        for (Map.Entry<LocalDate, List<Double>> entrada : valoresPorDia.entrySet()) {
            List<Double> valores = entrada.getValue();
            double promedio = valores.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            double minimo = valores.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
            double maximo = valores.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
            String estadoDia = "NORMAL";
            if (maximo >= evaluacion.umbralEmergencia()) {
                estadoDia = "PELIGRO DE INUNDACION";
            } else if (maximo >= evaluacion.umbralAlerta()) {
                estadoDia = "RIESGO DE INUNDACION";
            } else if (maximo >= evaluacion.umbralVigilancia()) {
                estadoDia = "VIGILANCIA";
            }
            dias.add(new PronosticoDiaDTO(numeroDia++, entrada.getKey(), promedio, minimo, maximo, estadoDia));
        }
        dto.setPronosticoDiario(dias);
        return dto;
    }

    // Genera la lista de recomendaciones ajustada por lluvia dominante y confiabilidad.
    private List<String> recomendaciones(EvaluacionRiesgo evaluacion) {
        List<String> recomendaciones = new ArrayList<>(recomendacionesPorNivel(evaluacion.nivel()));
        if (evaluacion.nivelLluvia().ordinal() > evaluacion.nivelCaudal().ordinal()) {
            recomendaciones.add("El riesgo proviene principalmente de la lluvia pronosticada: "
                    + "aunque el caudal todavía sea bajo, pueden ocurrir crecidas repentinas.");
        }
        if (evaluacion.nivelMedido() != null
                && evaluacion.nivelMedido().ordinal() > evaluacion.nivelCaudal().ordinal()) {
            recomendaciones.add("El caudal medido ahora en la estación del Canal ya supera lo que indica "
                    + "el pronóstico: la crecida está ocurriendo.");
        }
        if (!evaluacion.confiable()) {
            recomendaciones.add("Los datos no son completamente confiables; toma esta estimación "
                    + "como orientativa y consulta los avisos oficiales.");
        }
        return List.copyOf(recomendaciones);
    }

    // Devuelve las recomendaciones base correspondientes a cada nivel de alerta.
    private List<String> recomendacionesPorNivel(LectorDatosIngresados.NivelAlerta nivel) {
        return switch (nivel) {
            case EMERGENCIA -> List.of(
                    "Aléjate de la ribera y de las zonas bajas o inundables.",
                    "Busca un lugar alto y sigue las indicaciones de SINAPROC y de las autoridades locales.",
                    "No intentes cruzar calles, puentes ni cauces con agua.");
            case ALERTA -> List.of(
                    "Evita acercarte al cauce y a las zonas propensas a inundación.",
                    "Prepara un plan de salida y mantente atento a los avisos oficiales.",
                    "No dejes objetos ni vehículos en zonas bajas.");
            case VIGILANCIA -> List.of(
                    "Mantente atento a la evolución del río y a los avisos oficiales.",
                    "Revisa que tu familia y tus vecinos conozcan una ruta de evacuación.");
            case NORMAL -> List.of(
                    "No se requiere una acción inmediata.",
                    "Mantente informado por los canales oficiales.");
        };
    }

    /**
     * Simula un caudal para probar la clasificación y el envío de
     * notificaciones. No persiste un evento de riesgo: el resultado se marca
     * explícitamente como simulación.
     *
     * <p>Si {@code caudalSolicitado} es {@code null}, se usa un caudal
     * inmediatamente superior al umbral de emergencia del tramo. Así el botón
     * de la PWA no necesita conocer los umbrales.</p>
     *
     * @param reachId identificador del tramo en GEOGloWS
     * @param caudalSolicitado caudal en m³/s a simular, o {@code null} para superar el umbral de emergencia
     * @return DTO de alerta marcado como simulación
     * @throws IllegalArgumentException si {@code caudalSolicitado} es negativo o no finito
     * @throws IOException si ocurre un fallo inesperado distinto de la obtención de umbrales
     * @throws InterruptedException si el hilo es interrumpido durante la consulta de umbrales
     */
    public AlertaRioDTO simularInundacion(long reachId, Double caudalSolicitado)
            throws IOException, InterruptedException {
        LectorDatosIngresados.UmbralAlerta umbrales;
        try {
            umbrales = clienteGeoglows.obtenerUmbrales(reachId);
        } catch (IOException e) {
            umbrales = null;
        }

        double uVig = umbrales != null ? umbrales.caudalVigilancia : 15.0;
        double uAlt = umbrales != null ? umbrales.caudalAlerta : 30.0;
        double uEmg = umbrales != null ? umbrales.caudalEmergencia : 60.0;

        double caudalSimulado = caudalSolicitado != null
                ? caudalSolicitado
                : (uEmg > 0 ? uEmg * 1.2 : 75.0);
        if (!Double.isFinite(caudalSimulado) || caudalSimulado < 0) {
            throw new IllegalArgumentException("El caudal simulado debe ser un número positivo.");
        }

        LectorDatosIngresados.NivelAlerta nivel;
        if (caudalSimulado >= uEmg) {
            nivel = LectorDatosIngresados.NivelAlerta.EMERGENCIA;
        } else if (caudalSimulado >= uAlt) {
            nivel = LectorDatosIngresados.NivelAlerta.ALERTA;
        } else if (caudalSimulado >= uVig) {
            nivel = LectorDatosIngresados.NivelAlerta.VIGILANCIA;
        } else {
            nivel = LectorDatosIngresados.NivelAlerta.NORMAL;
        }

        Rio rio = rioRepository != null
                ? rioRepository.findFirstByGeoglowsId(reachId).orElse(null)
                : null;

        AlertaRioDTO sim = new AlertaRioDTO();
        sim.setReachId(reachId);
        sim.setRioId(rio != null ? rio.getId() : null);
        sim.setNombreRio(rio != null ? rio.getNombre() : "Tramo " + reachId);
        sim.setCaudalActualOInicial(caudalSimulado);
        sim.setCaudalMaximoPronosticado(caudalSimulado);
        sim.setUmbralVigilancia(uVig);
        sim.setUmbralAlerta(uAlt);
        sim.setUmbralEmergencia(uEmg);
        sim.setNivelAlerta(nivel.name());
        sim.setNivelRiesgoCaudal(nivel.name());
        sim.setNivelRiesgoLluvia("NO_EVALUADO");
        sim.setEstadoDatos("SIMULACION");
        sim.setDatosConfiables(false);
        sim.setSimulacion(true);
        sim.setFuenteCaudal("Escenario simulado (no es un dato real)");
        sim.setFuenteUmbrales(umbrales != null ? umbrales.fuenteCalibracion : "Configuración de referencia");
        sim.setFechaEvaluacion(Instant.now());
        sim.setMensaje("SIMULACION: " + generarMensajeAlerta(nivel, caudalSimulado));
        sim.setFactoresRiesgo(List.of(
                "Escenario simulado con caudal de " + String.format(Locale.US, "%.2f", caudalSimulado) + " m³/s.",
                "No se consultaron datos de precipitación para la simulación."
        ));
        sim.setAdvertencias(List.of(
                "Esta simulación no representa una condición real; solo se usa para probar las notificaciones push."
        ));
        sim.setRecomendaciones(recomendacionesPorNivel(nivel));
        return sim;
    }

    /**
     * Registra una suscripción heredada por correo electrónico o teléfono para un tramo.
     *
     * @param reachId identificador del tramo en GEOGloWS
     * @param nombreContacto nombre del suscriptor
     * @param contacto correo electrónico o número celular panameño válido
     * @return suscripción persistida en base de datos
     * @throws IllegalArgumentException si el nombre o el contacto no cumplen el formato válido
     */
    public SuscripcionAlerta suscribirUsuario(Long reachId, String nombreContacto, String contacto) {
        String nombreFinal = (nombreContacto == null || nombreContacto.isBlank()) ? "Usuario Demo" : nombreContacto.trim();
        String contactoFinal = (contacto == null || contacto.isBlank()) ? "usuario@demo.com" : contacto.trim();

        if (!"Usuario Demo".equalsIgnoreCase(nombreFinal) && !ValidadorContacto.esNombreValido(nombreFinal)) {
            throw new IllegalArgumentException("Nombre de contacto invalido. Debe contener letras y un formato valido.");
        }
        if (!"usuario@demo.com".equalsIgnoreCase(contactoFinal) && !ValidadorContacto.esContactoValido(contactoFinal)) {
            throw new IllegalArgumentException("Contacto invalido. Debe ser un correo electronico valido o celular de Panama (8 digitos iniciando con 6, ej: 6123-4567).");
        }

        SuscripcionAlerta suscripcion = new SuscripcionAlerta(reachId, nombreFinal, contactoFinal);
        return suscripcionRepository.save(suscripcion);
    }

    /**
     * Obtiene las suscripciones heredadas asociadas a un tramo.
     *
     * @param reachId identificador del tramo en GEOGloWS
     * @return lista de suscripciones registradas para el tramo
     */
    public List<SuscripcionAlerta> obtenerSuscripcionesPorTramo(Long reachId) {
        return suscripcionRepository.findByReachId(reachId);
    }

    /**
     * Obtiene el historial reciente de eventos de alerta de un tramo, acotado entre 1 y 100 elementos.
     *
     * @param reachId identificador del tramo en GEOGloWS
     * @param limite cantidad solicitada de eventos
     * @return lista de eventos ordenados del más reciente al más antiguo
     */
    public List<AlertaEventoDTO> obtenerHistorial(Long reachId, int limite) {
        int maximo = Math.min(Math.max(limite, 1), 100);
        return eventoRepository.findByReachIdOrderByFechaCreacionDesc(reachId, PageRequest.of(0, maximo))
                .stream()
                .map(AlertaEventoDTO::desde)
                .toList();
    }

    /**
     * Recupera el detalle de un evento de alerta por su identificador.
     *
     * @param eventoId identificador del evento en base de datos
     * @return detalle del evento convertido a DTO
     * @throws IllegalArgumentException si no existe un evento con el identificador indicado
     */
    public AlertaEventoDTO obtenerEvento(Long eventoId) {
        AlertaEvento evento = eventoRepository.findById(eventoId)
                .orElseThrow(() -> new IllegalArgumentException("No se encontró la alerta con ID: " + eventoId));
        return AlertaEventoDTO.desde(evento);
    }

    // Construye el texto base de alerta para el escenario de caudal simulado.
    private String generarMensajeAlerta(LectorDatosIngresados.NivelAlerta nivel, double caudalMax) {
        return switch (nivel) {
            case EMERGENCIA -> "PELIGRO DE INUNDACION: Caudal simulado (" + String.format(Locale.US, "%.2f", caudalMax)
                    + " m3/s) supera el umbral de emergencia.";
            case ALERTA -> "RIESGO DE INUNDACION: Caudal simulado (" + String.format(Locale.US, "%.2f", caudalMax)
                    + " m3/s) supera el umbral de alerta.";
            case VIGILANCIA -> "VIGILANCIA: Caudal simulado (" + String.format(Locale.US, "%.2f", caudalMax)
                    + " m3/s) por encima de niveles habituales.";
            case NORMAL -> "NORMAL: Caudal simulado (" + String.format(Locale.US, "%.2f", caudalMax)
                    + " m3/s) por debajo de los umbrales de riesgo.";
        };
    }
}
