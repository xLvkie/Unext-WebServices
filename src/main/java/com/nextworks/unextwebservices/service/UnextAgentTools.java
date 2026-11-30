package com.nextworks.unextwebservices.service;

import com.nextworks.unextwebservices.entity.JobOffer;
import com.nextworks.unextwebservices.entity.PostulantProfile;
import com.nextworks.unextwebservices.entity.StudentSkill;
import com.nextworks.unextwebservices.entity.User;
import com.nextworks.unextwebservices.entity.enums.Role;
import com.nextworks.unextwebservices.repository.InstitutionProfileRepository;
import com.nextworks.unextwebservices.repository.JobOfferRepository;
import com.nextworks.unextwebservices.repository.PostulantProfileRepository;
import com.nextworks.unextwebservices.repository.RecruiterProfileRepository;
import com.nextworks.unextwebservices.repository.StudentSkillRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class UnextAgentTools {

    private final AgentUserContext agentUserContext;
    private final JobOfferRepository jobOfferRepository;
    private final PostulantProfileRepository postulantProfileRepository;
    private final StudentSkillRepository studentSkillRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final InstitutionProfileRepository institutionProfileRepository;

    @Tool(description = "Lista vacantes activas reales de UNEXT: título, empresa, ciudad, modalidad, nivel y salario. Úsala antes de recomendar empleos.")
    @Transactional(readOnly = true)
    public String listActiveJobs() {
        List<JobOffer> jobs = jobOfferRepository.findByIsActiveTrue();
        if (jobs.isEmpty()) {
            return "No hay vacantes activas en UNEXT.";
        }
        return jobs.stream().limit(8).map(this::describeJob).collect(Collectors.joining("\n"));
    }

    @Tool(description = "Devuelve las habilidades del postulante autenticado. Solo funciona si el rol es POSTULANT.")
    @Transactional(readOnly = true)
    public String mySkills() {
        User user = requireRole(Role.POSTULANT);
        if (user == null) {
            return "Esta herramienta solo está disponible para un postulante.";
        }
        return postulantProfileRepository.findByUserId(user.getId())
                .map(profile -> {
                    List<StudentSkill> skills = studentSkillRepository.findByPostulantProfileId(profile.getId());
                    if (skills.isEmpty()) {
                        return "El postulante " + profile.getFirstName() + " todavía no registró habilidades. Carrera: "
                                + safe(profile.getCareer()) + ", ciclo: " + profile.getCurrentCycle() + ".";
                    }
                    String listed = skills.stream()
                            .map(skill -> skill.getName() + " (" + skill.getMasteryLevel() + ")")
                            .collect(Collectors.joining(", "));
                    return "Habilidades de " + profile.getFirstName() + " " + profile.getLastName()
                            + " (" + safe(profile.getCareer()) + "): " + listed;
                })
                .orElse("El postulante aún no completó su perfil.");
    }

    @Tool(description = "Lista las vacantes activas publicadas por la empresa del reclutador autenticado.")
    @Transactional(readOnly = true)
    public String myCompanyJobs() {
        User user = requireRole(Role.RECRUITER);
        if (user == null) {
            return "Esta herramienta solo está disponible para un reclutador.";
        }
        return recruiterProfileRepository.findByUserId(user.getId())
                .map(profile -> {
                    List<JobOffer> jobs = jobOfferRepository.findByRecruiterProfileIdOrderByCreatedAtDesc(profile.getId())
                            .stream().filter(job -> Boolean.TRUE.equals(job.getIsActive())).limit(8).toList();
                    if (jobs.isEmpty()) {
                        return "La empresa " + profile.getCompanyName() + " no tiene vacantes activas.";
                    }
                    return jobs.stream().map(this::describeJob).collect(Collectors.joining("\n"));
                })
                .orElse("El reclutador aún no completó el perfil de empresa.");
    }

    @Tool(description = "Resume cuántos alumnos verificados tiene la institución autenticada.")
    @Transactional(readOnly = true)
    public String institutionSnapshot() {
        User user = requireRole(Role.INSTITUTION);
        if (user == null) {
            return "Esta herramienta solo está disponible para una institución.";
        }
        return institutionProfileRepository.findByUserId(user.getId())
                .map(profile -> {
                    long verified = postulantProfileRepository.countVerifiedByInstitutionAndCareer(profile.getId(), "");
                    long students = postulantProfileRepository.countStudentsByInstitutionAndCareer(profile.getId(), "");
                    return "Institución " + profile.getName() + ": " + students + " alumnos vinculados y "
                            + verified + " verificados.";
                })
                .orElse("La institución aún no completó su perfil.");
    }

    private User requireRole(Role role) {
        User user = agentUserContext.get();
        if (user == null || user.getRole() != role) {
            return null;
        }
        return user;
    }

    private String describeJob(JobOffer job) {
        String company = job.getRecruiterProfile() == null ? "Empresa" : safe(job.getRecruiterProfile().getCompanyName());
        return "- " + job.getTitle() + " | " + company
                + " | " + safe(job.getLocation())
                + " | " + job.getModality()
                + " | " + job.getExperienceLevel()
                + " | S/ " + job.getMinSalary() + " - " + job.getMaxSalary();
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "sin dato" : value;
    }
}
