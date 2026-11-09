package com.pulsos.medicina.service;


import com.pulsos.medicina.model.Consulta;
import com.pulsos.medicina.model.DocumentoAdjunto;
import com.pulsos.medicina.model.Paciente;
import com.pulsos.medicina.repository.ConsultaRepository;
import com.pulsos.medicina.repository.DocumentoRepository;
import com.pulsos.medicina.repository.PacienteRepository;

import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class PacienteService {

    private final PacienteRepository pacienteRepo;
    private final DocumentoRepository docRepo;
    private final ConsultaRepository consultaRepo;

    private final Path uploadDir;
    private final R2StorageService r2StorageService;

    public PacienteService(
            PacienteRepository pacienteRepo,
            DocumentoRepository docRepo,
            ConsultaRepository consultaRepo,
            R2StorageService r2StorageService,
            @org.springframework.beans.factory.annotation.Value(
                "${app.upload.dir:uploads}"
            ) String uploadPath) {

        this.uploadDir = Paths.get(uploadPath)
                .toAbsolutePath()
                .normalize();

        this.pacienteRepo = pacienteRepo;
        this.docRepo = docRepo;
        this.consultaRepo = consultaRepo;
        this.r2StorageService = r2StorageService;

        try {
            Files.createDirectories(uploadDir);
        } catch (IOException e) {
            throw new RuntimeException(
                    "No se pudo inicializar la carpeta de adjuntos", e);
        }
    }

    public List<Paciente> listarTodos(String busqueda) {

        if (busqueda != null && !busqueda.trim().isEmpty()) {
            return pacienteRepo
                    .findByNombreCompletoContainingIgnoreCaseOrDniContaining(
                            busqueda.trim(),
                            busqueda.trim()
                    );
        }

        return pacienteRepo.findAll();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public java.util.List<DocumentoAdjunto> listarAdjuntosPorPaciente(Long pacienteId) {
        return docRepo.findByPacienteId(pacienteId);
    }

    public Paciente buscarPorId(Long id) {

        return pacienteRepo.findById(id)
                .orElseThrow(() ->
                        new RuntimeException("Paciente no encontrado"));
    }

    public Paciente guardar(Paciente paciente) {

        if (paciente.getId() != null) {

            Paciente existente = buscarPorId(paciente.getId());

            existente.setNombreCompleto(paciente.getNombreCompleto());
            existente.setDni(paciente.getDni());
            existente.setFechaNacimiento(paciente.getFechaNacimiento());
            existente.setTelefono(paciente.getTelefono());
            existente.setEmail(paciente.getEmail());
            existente.setObraSocial(paciente.getObraSocial());
            existente.setPlanObraSocial(paciente.getPlanObraSocial());
            existente.setNumeroAfiliado(paciente.getNumeroAfiliado());
            existente.setGrupoSanguineo(paciente.getGrupoSanguineo());
            existente.setAntecedentesMedicos(
                    paciente.getAntecedentesMedicos()
            );
            existente.setAlergias(paciente.getAlergias());
            existente.setAntecedentesFamiliares(paciente.getAntecedentesFamiliares());
            existente.setAntecedentesQuirurgicos(paciente.getAntecedentesQuirurgicos());
            existente.setMedicacionHabitual(paciente.getMedicacionHabitual());

            return pacienteRepo.save(existente);
        }

        return pacienteRepo.save(paciente);
    }

    @Transactional
    public void eliminarPaciente(Long pacienteId) {

        Paciente paciente = buscarPorId(pacienteId);

        List<String> archivos = new ArrayList<>();

        for (DocumentoAdjunto doc : paciente.getAdjuntos()) {
            archivos.add(doc.getNombreArchivoAlmacenado());
        }

        pacienteRepo.delete(paciente);
        pacienteRepo.flush();

        if (TransactionSynchronizationManager
                .isSynchronizationActive()) {

            TransactionSynchronizationManager
                    .registerSynchronization(
                            new TransactionSynchronization() {

                                @Override
                                public void afterCommit() {

                                    for (String nombre : archivos) {
                                        try {
                                            r2StorageService.eliminar(nombre);
                                            Files.deleteIfExists(uploadDir.resolve(nombre));
                                        } catch (IOException e) {
                                            System.err.println(
                                                    "No se pudo eliminar el archivo: "
                                                            + nombre
                                            );
                                        }
                                    }
                                }
                            }
                    );
        }
    }

    public void agregarConsulta(
            Long pacienteId,
            Consulta consulta) {

        Paciente paciente = buscarPorId(pacienteId);

        if (consulta.getFecha() == null) {
            throw new IllegalArgumentException("La fecha es obligatoria");
        }
        if (consulta.getFecha().isAfter(java.time.LocalDateTime.now())) {
            throw new IllegalArgumentException("La fecha no puede ser futura");
        }
        consulta.setPaciente(paciente);

        consultaRepo.save(consulta);
    }

    @Transactional(readOnly = true)
    public List<Consulta> listarConsultasPorPaciente(Long pacienteId) {
        return consultaRepo.findByPacienteIdOrderByFechaDesc(pacienteId);
    }

    public Consulta buscarConsultaPorId(Long consultaId) {

        return consultaRepo.findById(consultaId)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Historia clínica no encontrada"
                        ));
    }

    public void actualizarConsulta(
            Long pacienteId,
            Long consultaId,
            Consulta datos) {

        Consulta consulta = buscarConsultaPorId(consultaId);

        if (!consulta.getPaciente()
                .getId()
                .equals(pacienteId)) {

            throw new RuntimeException(
                    "La historia clínica no pertenece al paciente indicado"
            );
        }

        if (datos.getFecha() == null) {
            throw new IllegalArgumentException("La fecha es obligatoria");
        }
        if (datos.getFecha().isAfter(java.time.LocalDateTime.now())) {
            throw new IllegalArgumentException("La fecha no puede ser futura");
        }
        consulta.setFecha(datos.getFecha());
        consulta.setMedicoTratante(datos.getMedicoTratante());
        consulta.setMatriculaMedico(datos.getMatriculaMedico());
        consulta.setMotivo(datos.getMotivo());
        consulta.setDiagnostico(datos.getDiagnostico());
        consulta.setTratamiento(datos.getTratamiento());
        consulta.setEnfermedadActual(datos.getEnfermedadActual());
        consulta.setExamenFisico(datos.getExamenFisico());
        consulta.setDiagnosticosSecundarios(datos.getDiagnosticosSecundarios());
        consulta.setEvolucion(datos.getEvolucion());
        consulta.setPlanSeguimiento(datos.getPlanSeguimiento());
        consulta.setPresionSistolica(datos.getPresionSistolica());
        consulta.setPresionDiastolica(datos.getPresionDiastolica());
        consulta.setFrecuenciaCardiaca(datos.getFrecuenciaCardiaca());
        consulta.setFrecuenciaRespiratoria(datos.getFrecuenciaRespiratoria());
        consulta.setSaturacionOxigeno(datos.getSaturacionOxigeno());
        consulta.setPesoKg(datos.getPesoKg());
        consulta.setTallaCm(datos.getTallaCm());
        consulta.setTemperaturaC(datos.getTemperaturaC());
        consulta.setProximoControl(datos.getProximoControl());

        consultaRepo.save(consulta);
    }

    public void eliminarConsulta(
            Long pacienteId,
            Long consultaId) {

        Consulta consulta = buscarConsultaPorId(consultaId);

        if (!consulta.getPaciente()
                .getId()
                .equals(pacienteId)) {

            throw new RuntimeException(
                    "La historia clínica no pertenece al paciente indicado"
            );
        }

        consultaRepo.delete(consulta);
    }

    public void adjuntarArchivo(
            Long pacienteId,
            MultipartFile file,
            String tipo,
            String descripcion,
            String usuario,
            Long consultaId) throws IOException {

        if (file.isEmpty()) {
            return;
        }

        Paciente paciente = buscarPorId(pacienteId);

        Consulta consultaAsociada = null;

        if (consultaId != null) {
            consultaAsociada = buscarConsultaPorId(consultaId);

            if (!consultaAsociada.getPaciente().getId().equals(pacienteId)) {
                throw new IllegalArgumentException(
                    "La consulta seleccionada no pertenece al paciente"
                );
            }
        }

        String originalName = file.getOriginalFilename();

        String extension = "";

        if (originalName != null &&
                originalName.contains(".")) {

            extension = originalName.substring(
                    originalName.lastIndexOf(".")
            );
        }

        String storedName =
                UUID.randomUUID() + extension;

        r2StorageService.subir(storedName, file);

        DocumentoAdjunto adjunto =
                new DocumentoAdjunto();

        adjunto.setNombreArchivoOriginal(originalName);
        adjunto.setNombreArchivoAlmacenado(storedName);
        adjunto.setTipoDocumento(tipo);

        adjunto.setDescripcion(
                descripcion != null &&
                        !descripcion.trim().isEmpty()
                        ? descripcion.trim()
                        : originalName
        );

        adjunto.setContentType(file.getContentType());
        adjunto.setTamanio(file.getSize());

        adjunto.setSubidoPor(
                usuario != null
                        ? usuario
                        : "Sistema"
        );

        adjunto.setPaciente(paciente);
        adjunto.setConsulta(consultaAsociada);

        docRepo.save(adjunto);
    }

    public Resource cargarArchivoComoRecurso(String storedName) {

        Resource remoto = r2StorageService.descargar(storedName);

        if (remoto != null) {
            return remoto;
        }

        try {
            Path filePath = uploadDir.resolve(storedName).normalize();

            if (!filePath.startsWith(uploadDir)) {
                throw new RuntimeException("Nombre de archivo no valido");
            }

            Resource local = new UrlResource(filePath.toUri());

            if (local.exists() && local.isReadable()) {
                return local;
            }

            throw new RuntimeException("Archivo no encontrado en R2 ni en disco");

        } catch (MalformedURLException e) {
            throw new RuntimeException("Ruta no valida", e);
        }
    }

    public DocumentoAdjunto buscarDocumentoPorId(
            Long id) {

        return docRepo.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Documento no encontrado"
                        ));
    }

    public void eliminarDocumento(Long docId) {

        DocumentoAdjunto doc = buscarDocumentoPorId(docId);

        r2StorageService.eliminar(doc.getNombreArchivoAlmacenado());

        try {
            Files.deleteIfExists(
                uploadDir.resolve(doc.getNombreArchivoAlmacenado())
            );
        } catch (Exception ignored) {
        }

        docRepo.delete(doc);
    }
}
