package com.pulsos.medicina.controller;

import com.pulsos.medicina.model.Consulta;
import com.pulsos.medicina.model.DocumentoAdjunto;
import com.pulsos.medicina.model.Paciente;
import com.pulsos.medicina.model.Usuario;
import com.pulsos.medicina.service.PacienteService;
import com.pulsos.medicina.service.PdfExportService;
import com.pulsos.medicina.service.UsuarioService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Controller
@RequestMapping("/pacientes")
public class PacienteController {

    private final PacienteService pacienteService;
    private final PdfExportService pdfExportService;
    private final UsuarioService usuarioService;

    public PacienteController(PacienteService pacienteService,
                              PdfExportService pdfExportService,
                              UsuarioService usuarioService) {
        this.pacienteService = pacienteService;
        this.pdfExportService = pdfExportService;
        this.usuarioService = usuarioService;
    }

    @GetMapping
    public String index(@RequestParam(value = "q", required = false) String q, Model model) {
        model.addAttribute("pacientes", pacienteService.listarTodos(q));
        model.addAttribute("busqueda", q);
        return "pacientes/lista";
    }

    @GetMapping("/nuevo")
    public String formularioNuevo(Model model) {
        model.addAttribute("paciente", new Paciente());
        model.addAttribute("esEdicion", false);
        return "pacientes/formulario";
    }

    @GetMapping("/editar/{id}")
    public String formularioEditar(@PathVariable Long id, Model model) {
        Paciente paciente = pacienteService.buscarPorId(id);
        model.addAttribute("paciente", paciente);
        model.addAttribute("esEdicion", true);
        return "pacientes/formulario";
    }

    @PostMapping("/guardar")
    public String guardar(@ModelAttribute("paciente") Paciente paciente) {
        pacienteService.guardar(paciente);
        return "redirect:/pacientes/" + paciente.getId();
    }

    private boolean esAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private Usuario usuarioAutenticado(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            throw new AccessDeniedException("Debe iniciar sesión");
        }
        return usuarioService.buscarPorUsername(auth.getName())
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new AccessDeniedException("Usuario no encontrado o inactivo"));
    }

    private String nombreProfesional(Usuario usuario) {
        String nombre = usuario.getNombreCompleto();
        return nombre != null && !nombre.isBlank() ? nombre.trim() : usuario.getUsername();
    }

    private void cargarProfesionales(Model model, Authentication auth, Consulta consulta) {
        Usuario conectado = usuarioAutenticado(auth);
        boolean admin = esAdmin(auth);
        model.addAttribute("esAdminClinico", admin);
        model.addAttribute("medicoLogueado", nombreProfesional(conectado));
        List<Usuario> medicos = usuarioService.listarMedicos();
        model.addAttribute("medicosDisponibles", medicos);
        if (admin && consulta != null && consulta.getMedicoTratante() != null) {
            medicos.stream()
                    .filter(u -> nombreProfesional(u).equals(consulta.getMedicoTratante()))
                    .findFirst()
                    .ifPresent(u -> model.addAttribute("medicoSeleccionado", u.getUsername()));
        }
    }

    private void asignarMedico(Consulta consulta, Authentication auth, String medicoSeleccionado) {
        Usuario conectado = usuarioAutenticado(auth);
        Usuario profesional;
        if (esAdmin(auth)) {
            if (medicoSeleccionado == null || medicoSeleccionado.isBlank()) {
                throw new IllegalArgumentException("Seleccione un médico tratante");
            }
            profesional = usuarioService.listarMedicos().stream()
                    .filter(u -> u.getUsername().equals(medicoSeleccionado))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("El médico seleccionado no está habilitado"));
        } else {
            boolean medico = auth.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_MEDICO".equals(a.getAuthority()));
            if (!medico) {
                throw new AccessDeniedException("No tiene permiso para registrar evoluciones");
            }
            profesional = conectado;
        }
        consulta.setMedicoTratante(nombreProfesional(profesional));
        consulta.setMatriculaMedico(profesional.getMatricula());
    }

    /**
     * Prepara los documentos agrupados por consulta.
     * La clave 0 representa documentos sin consulta asociada.
     */
    private void cargarGruposAdjuntos(Long pacienteId, Model model) {
        java.util.List<com.pulsos.medicina.model.DocumentoAdjunto> adjuntos =
                pacienteService.listarAdjuntosPorPaciente(pacienteId);

        java.util.Map<Long, java.util.List<com.pulsos.medicina.model.DocumentoAdjunto>>
                documentosPorConsulta = new java.util.LinkedHashMap<>();

        java.util.List<com.pulsos.medicina.model.Consulta> consultas =
                pacienteService.listarConsultasPorPaciente(pacienteId);

        // Primero las consultas, ordenadas por fecha descendente.
        for (com.pulsos.medicina.model.Consulta consulta : consultas) {
            java.util.List<com.pulsos.medicina.model.DocumentoAdjunto> documentos =
                    new java.util.ArrayList<>();

            for (com.pulsos.medicina.model.DocumentoAdjunto doc : adjuntos) {
                if (doc.getConsulta() != null
                        && consulta.getId().equals(doc.getConsulta().getId())) {
                    documentos.add(doc);
                }
            }

            if (!documentos.isEmpty()) {
                documentosPorConsulta.put(consulta.getId(), documentos);
            }
        }

        // Los documentos anteriores, sin consulta, quedan al final.
        java.util.List<com.pulsos.medicina.model.DocumentoAdjunto> generales =
                new java.util.ArrayList<>();

        for (com.pulsos.medicina.model.DocumentoAdjunto doc : adjuntos) {
            if (doc.getConsulta() == null) {
                generales.add(doc);
            }
        }

        if (!generales.isEmpty()) {
            documentosPorConsulta.put(0L, generales);
        }

        model.addAttribute("adjuntos", adjuntos);
        model.addAttribute("documentosPorConsulta", documentosPorConsulta);
    }

    @GetMapping("/{id}")
    public String verHistoriaClinica(@PathVariable Long id, Model model, Authentication auth) {
        Paciente paciente = pacienteService.buscarPorId(id);
        model.addAttribute("paciente", paciente);
        model.addAttribute("consultas", pacienteService.listarConsultasPorPaciente(id));
        cargarGruposAdjuntos(id, model);
        model.addAttribute("nuevaConsulta", new Consulta());
        model.addAttribute("consultaEditando", null);
        cargarProfesionales(model, auth, null);
        return "pacientes/historia-clinica";
    }

    @GetMapping("/{id}/consultas/{consultaId}/editar")
    public String editarConsulta(@PathVariable Long id, @PathVariable Long consultaId,
                                 Model model, Authentication auth) {
        Paciente paciente = pacienteService.buscarPorId(id);
        Consulta consulta = pacienteService.buscarConsultaPorId(consultaId);
        if (!consulta.getPaciente().getId().equals(id)) {
            throw new RuntimeException("La historia clínica no pertenece al paciente indicado");
        }
        model.addAttribute("paciente", paciente);
        model.addAttribute("consultas", pacienteService.listarConsultasPorPaciente(id));
        cargarGruposAdjuntos(id, model);
        model.addAttribute("nuevaConsulta", consulta);
        model.addAttribute("consultaEditando", consulta);
        cargarProfesionales(model, auth, consulta);
        return "pacientes/historia-clinica";
    }

    @PostMapping("/{id}/consultas")
    public String agregarConsulta(@PathVariable Long id,
                                  @ModelAttribute Consulta nuevaConsulta,
                                  @RequestParam(value = "medicoSeleccionado", required = false) String medicoSeleccionado,
                                  Authentication auth) {
        asignarMedico(nuevaConsulta, auth, medicoSeleccionado);
        pacienteService.agregarConsulta(id, nuevaConsulta);
        return "redirect:/pacientes/" + id;
    }

    @PostMapping("/{id}/consultas/{consultaId}/editar")
    public String actualizarConsulta(@PathVariable Long id, @PathVariable Long consultaId,
                                     @ModelAttribute Consulta consulta,
                                     @RequestParam(value = "medicoSeleccionado", required = false) String medicoSeleccionado,
                                     Authentication auth) {
        asignarMedico(consulta, auth, medicoSeleccionado);
        pacienteService.actualizarConsulta(id, consultaId, consulta);
        return "redirect:/pacientes/" + id;
    }

    @PostMapping("/{id}/consultas/{consultaId}/eliminar")
    public String eliminarConsulta(@PathVariable Long id, @PathVariable Long consultaId) {
        pacienteService.eliminarConsulta(id, consultaId);
        return "redirect:/pacientes/" + id;
    }

    @PostMapping("/{id}/eliminar")
    public String eliminarPaciente(@PathVariable Long id) {
        pacienteService.eliminarPaciente(id);
        return "redirect:/pacientes";
    }

    @PostMapping("/{id}/adjuntos")
    public String subirDocumento(@PathVariable Long id,
                                 @RequestParam("archivo") MultipartFile[] archivos,
                                 @RequestParam("tipo") String tipo,
                                 @RequestParam(value = "descripcion", required = false) String descripcion,
                                 @RequestParam(value = "consultaId", required = false) Long consultaId,
                                 Authentication auth) {
        try {
            String usuario = auth != null ? auth.getName() : "Médico";
            if (archivos != null) {
                for (MultipartFile archivo : archivos) {
                    if (archivo != null && !archivo.isEmpty()) {
                        pacienteService.adjuntarArchivo(
                            id, archivo, tipo, descripcion, usuario, consultaId
                        );
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return "redirect:/pacientes/" + id;
    }

    @GetMapping("/adjuntos/{docId}/eliminar")
    public String eliminarDocumento(@PathVariable Long docId, @RequestParam("pacienteId") Long pacienteId) {
        pacienteService.eliminarDocumento(docId);
        return "redirect:/pacientes/" + pacienteId;
    }

    @GetMapping("/archivos/{docId}")
    @ResponseBody
    public ResponseEntity<Resource> descargarArchivo(@PathVariable Long docId) {
        DocumentoAdjunto doc = pacienteService.buscarDocumentoPorId(docId);
        Resource file = pacienteService.cargarArchivoComoRecurso(doc.getNombreArchivoAlmacenado());
        String mediaType = doc.getContentType() != null ? doc.getContentType() : "application/octet-stream";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mediaType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + doc.getNombreArchivoOriginal() + "\"")
                .body(file);
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> descargarHistoriaClinicaPdf(@PathVariable Long id) {
        Paciente paciente = pacienteService.buscarPorId(id);
        byte[] pdfBytes = pdfExportService.generarHistoriaClinicaPdf(paciente);
        String nombrePdf = "Historia_Clinica_" + paciente.getDni() + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nombrePdf + "\"")
                .body(pdfBytes);
    }
}
