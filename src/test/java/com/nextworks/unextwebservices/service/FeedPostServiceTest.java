package com.nextworks.unextwebservices.service;

import com.nextworks.unextwebservices.controller.FeedPostController;
import com.nextworks.unextwebservices.dto.feed.FeedPostImportantRequestDTO;
import com.nextworks.unextwebservices.dto.feed.FeedPostRequestDTO;
import com.nextworks.unextwebservices.dto.feed.FeedPostResponseDTO;
import com.nextworks.unextwebservices.dto.feed.FeedPostUpdateDTO;
import com.nextworks.unextwebservices.entity.FeedPost;
import com.nextworks.unextwebservices.entity.InstitutionProfile;
import com.nextworks.unextwebservices.entity.PostulantProfile;
import com.nextworks.unextwebservices.entity.RecruiterProfile;
import com.nextworks.unextwebservices.entity.User;
import com.nextworks.unextwebservices.entity.enums.Role;
import com.nextworks.unextwebservices.repository.FeedCommentRepository;
import com.nextworks.unextwebservices.repository.FeedPostRepository;
import com.nextworks.unextwebservices.repository.InstitutionProfileRepository;
import com.nextworks.unextwebservices.repository.PostulantProfileRepository;
import com.nextworks.unextwebservices.repository.RecruiterProfileRepository;
import com.nextworks.unextwebservices.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class FeedPostServiceTest {

    @Mock private FeedPostRepository feedPostRepository;
    @Mock private FeedCommentRepository feedCommentRepository;
    @Mock private UserRepository userRepository;
    @Mock private PostulantProfileRepository postulantRepository;
    @Mock private RecruiterProfileRepository recruiterRepository;
    @Mock private InstitutionProfileRepository institutionRepository;
    @Mock private NotificationService notificationService;

    private FeedPostService feedPostService;
    private JsonMapper strictMapper;

    @BeforeEach
    void setUp() {
        feedPostService = new FeedPostService(
                feedPostRepository,
                feedCommentRepository,
                userRepository,
                postulantRepository,
                recruiterRepository,
                institutionRepository,
                notificationService
        );
        strictMapper = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();

        lenient().when(feedPostRepository.findExpiredNormalPosts(any(LocalDateTime.class)))
                .thenReturn(List.of());
        lenient().when(feedCommentRepository.countByPostId(any(UUID.class))).thenReturn(0L);
        lenient().when(feedPostRepository.saveAndFlush(any(FeedPost.class))).thenAnswer(inv -> {
            FeedPost post = inv.getArgument(0);
            if (post.getId() == null) {
                post.setId(UUID.randomUUID());
            }
            return post;
        });
    }

    private User buildUser(Role role, String email) {
        return User.builder()
                .id(UUID.randomUUID())
                .email(email)
                .passwordHash("encoded")
                .role(role)
                .build();
    }

    private void stubProfileFor(User user) {
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        switch (user.getRole()) {
            case POSTULANT -> when(postulantRepository.findByUserId(user.getId())).thenReturn(Optional.of(
                    PostulantProfile.builder()
                            .id(UUID.randomUUID())
                            .user(user)
                            .firstName("Ana")
                            .lastName("Perez")
                            .headline("Ing. Software")
                            .isVerified(true)
                            .isInstitutionVerified(true)
                            .build()
            ));
            case RECRUITER -> when(recruiterRepository.findByUserId(user.getId())).thenReturn(Optional.of(
                    RecruiterProfile.builder()
                            .id(UUID.randomUUID())
                            .user(user)
                            .companyName("TechCorp")
                            .ruc("20123456789")
                            .industry("Tecnologia")
                            .isVerified(true)
                            .isValidated(true)
                            .build()
            ));
            case INSTITUTION -> when(institutionRepository.findByUserId(user.getId())).thenReturn(Optional.of(
                    InstitutionProfile.builder()
                            .id(UUID.randomUUID())
                            .user(user)
                            .name("UNMSM")
                            .domain("unmsm.edu.pe")
                            .isVerified(true)
                            .build()
            ));
        }
    }

    @Test
    void responseDtoSerializesExactIsImportantKeyWithoutDuplicateImportantKey() throws Exception {
        FeedPostResponseDTO importantDto = FeedPostResponseDTO.builder()
                .id(UUID.randomUUID())
                .content("Hito importante")
                .isImportant(true)
                .build();
        FeedPostResponseDTO normalDto = FeedPostResponseDTO.builder()
                .id(UUID.randomUUID())
                .content("Post normal")
                .isImportant(false)
                .build();

        JsonNode importantNode = strictMapper.readTree(strictMapper.writeValueAsString(importantDto));
        JsonNode normalNode = strictMapper.readTree(strictMapper.writeValueAsString(normalDto));

        assertThat(importantNode.has("isImportant")).isTrue();
        assertThat(importantNode.get("isImportant").asBoolean()).isTrue();
        assertThat(importantNode.has("important")).isFalse();

        assertThat(normalNode.has("isImportant")).isTrue();
        assertThat(normalNode.get("isImportant").asBoolean()).isFalse();
        assertThat(normalNode.has("important")).isFalse();
    }

    @Test
    void requestDtosDeserializeBothIsImportantAndImportantUnderStrictJackson() {
        FeedPostRequestDTO createCanonical = strictMapper.readValue(
                "{\"content\":\"Hola\",\"mediaUrls\":[\"https://img.test/1.png\"],\"isImportant\":true}",
                FeedPostRequestDTO.class
        );
        FeedPostRequestDTO createAlias = strictMapper.readValue(
                "{\"content\":\"Hola\",\"important\":true}",
                FeedPostRequestDTO.class
        );
        assertThat(createCanonical.getIsImportant()).isTrue();
        assertThat(createAlias.getIsImportant()).isTrue();

        FeedPostUpdateDTO updateCanonical = strictMapper.readValue(
                "{\"content\":\"Editado\",\"isImportant\":false}",
                FeedPostUpdateDTO.class
        );
        FeedPostUpdateDTO updateAlias = strictMapper.readValue(
                "{\"content\":\"Editado\",\"important\":true}",
                FeedPostUpdateDTO.class
        );
        assertThat(updateCanonical.getIsImportant()).isFalse();
        assertThat(updateAlias.getIsImportant()).isTrue();

        FeedPostImportantRequestDTO patchCanonical = strictMapper.readValue(
                "{\"isImportant\":true}",
                FeedPostImportantRequestDTO.class
        );
        FeedPostImportantRequestDTO patchAlias = strictMapper.readValue(
                "{\"important\":false}",
                FeedPostImportantRequestDTO.class
        );
        assertThat(patchCanonical.getIsImportant()).isTrue();
        assertThat(patchAlias.getIsImportant()).isFalse();
    }

    @Test
    void createPostSetsExpirationAndEnforcesRoleQuotas() {
        User postulant = buildUser(Role.POSTULANT, "post@unext.pe");
        stubProfileFor(postulant);
        when(feedPostRepository.countByAuthorIdAndIsImportantTrue(postulant.getId())).thenReturn(2L);

        FeedPostRequestDTO importantReq = new FeedPostRequestDTO();
        importantReq.setContent("  Publicacion destacada  ");
        importantReq.setMediaUrls(List.of(" https://cdn.unext.pe/a.png ", " "));
        importantReq.setIsImportant(true);

        FeedPostResponseDTO importantRes = feedPostService.createPost(postulant.getEmail(), importantReq);
        assertThat(importantRes.getIsImportant()).isTrue();
        assertThat(importantRes.getExpiresAt()).isNull();
        assertThat(importantRes.getContent()).isEqualTo("Publicacion destacada");
        assertThat(importantRes.getMediaUrls()).containsExactly("https://cdn.unext.pe/a.png");

        FeedPostRequestDTO normalReq = new FeedPostRequestDTO();
        normalReq.setContent("Publicacion normal");
        normalReq.setIsImportant(false);
        LocalDateTime before = LocalDateTime.now();
        FeedPostResponseDTO normalRes = feedPostService.createPost(postulant.getEmail(), normalReq);
        assertThat(normalRes.getIsImportant()).isFalse();
        assertThat(normalRes.getExpiresAt()).isAfter(before.plusDays(6).plusHours(23));

        // Cuota máxima POSTULANT = 3
        when(feedPostRepository.countByAuthorIdAndIsImportantTrue(postulant.getId())).thenReturn(3L);
        assertThatThrownBy(() -> feedPostService.createPost(postulant.getEmail(), importantReq))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).contains("3").contains("Postulante");
                });

        // Cuota máxima RECRUITER = 5
        User recruiter = buildUser(Role.RECRUITER, "hr@techcorp.pe");
        stubProfileFor(recruiter);
        when(feedPostRepository.countByAuthorIdAndIsImportantTrue(recruiter.getId())).thenReturn(5L);
        assertThatThrownBy(() -> feedPostService.createPost(recruiter.getEmail(), importantReq))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).contains("5").contains("Reclutador");
                });

        // Cuota máxima INSTITUTION = 6
        User institution = buildUser(Role.INSTITUTION, "rectorado@unmsm.edu.pe");
        stubProfileFor(institution);
        when(feedPostRepository.countByAuthorIdAndIsImportantTrue(institution.getId())).thenReturn(6L);
        assertThatThrownBy(() -> feedPostService.createPost(institution.getEmail(), importantReq))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).contains("6").contains("Institución");
                });
    }

    @Test
    void updatePostEditsContentMediaImportantAndValidatesOwnership() {
        User author = buildUser(Role.POSTULANT, "autor@unext.pe");
        User other = buildUser(Role.POSTULANT, "otro@unext.pe");
        stubProfileFor(author);
        when(userRepository.findByEmail(other.getEmail())).thenReturn(Optional.of(other));

        UUID postId = UUID.randomUUID();
        FeedPost post = FeedPost.builder()
                .id(postId)
                .author(author)
                .content("Texto original")
                .mediaUrls(new ArrayList<>(List.of("https://cdn.unext.pe/old.png")))
                .isImportant(false)
                .expiresAt(LocalDateTime.now().plusDays(5))
                .build();

        when(feedPostRepository.findById(postId)).thenReturn(Optional.of(post));
        when(feedPostRepository.countByAuthorIdAndIsImportantTrueAndIdNot(author.getId(), postId)).thenReturn(2L);

        // Otro usuario -> 403
        FeedPostUpdateDTO unauthorizedUpdate = new FeedPostUpdateDTO();
        unauthorizedUpdate.setContent("Hack");
        assertThatThrownBy(() -> feedPostService.updatePost(postId, other.getEmail(), unauthorizedUpdate))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        // Contenido en blanco -> 400
        FeedPostUpdateDTO blankUpdate = new FeedPostUpdateDTO();
        blankUpdate.setContent("   ");
        assertThatThrownBy(() -> feedPostService.updatePost(postId, author.getEmail(), blankUpdate))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // Editar texto, media e importante = true -> expiresAt debe pasar a null
        FeedPostUpdateDTO toImportant = new FeedPostUpdateDTO();
        toImportant.setContent("  Texto actualizado  ");
        toImportant.setMediaUrls(List.of("https://cdn.unext.pe/new.png"));
        toImportant.setIsImportant(true);

        FeedPostResponseDTO updatedImportant = feedPostService.updatePost(postId, author.getEmail(), toImportant);
        assertThat(updatedImportant.getContent()).isEqualTo("Texto actualizado");
        assertThat(updatedImportant.getMediaUrls()).containsExactly("https://cdn.unext.pe/new.png");
        assertThat(updatedImportant.getIsImportant()).isTrue();
        assertThat(updatedImportant.getExpiresAt()).isNull();

        // Desmarcar importante -> restaura TTL de 7 días
        FeedPostUpdateDTO toNormal = new FeedPostUpdateDTO();
        toNormal.setIsImportant(false);
        LocalDateTime beforeUnpin = LocalDateTime.now();
        FeedPostResponseDTO updatedNormal = feedPostService.updatePost(postId, author.getEmail(), toNormal);
        assertThat(updatedNormal.getIsImportant()).isFalse();
        assertThat(updatedNormal.getExpiresAt()).isAfter(beforeUnpin.plusDays(6).plusHours(23));

        // Superar cuota al pasar a importante -> 400
        when(feedPostRepository.countByAuthorIdAndIsImportantTrueAndIdNot(author.getId(), postId)).thenReturn(3L);
        FeedPostUpdateDTO exceedQuota = new FeedPostUpdateDTO();
        exceedQuota.setIsImportant(true);
        assertThatThrownBy(() -> feedPostService.updatePost(postId, author.getEmail(), exceedQuota))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void toggleImportantSupportsToggleAndExplicitIdempotentStateAndValidatesOwnershipAndQuota() {
        User author = buildUser(Role.POSTULANT, "autor@unext.pe");
        User other = buildUser(Role.RECRUITER, "ajeno@corp.pe");
        stubProfileFor(author);
        when(userRepository.findByEmail(other.getEmail())).thenReturn(Optional.of(other));

        UUID postId = UUID.randomUUID();
        FeedPost post = FeedPost.builder()
                .id(postId)
                .author(author)
                .content("Mi logro")
                .isImportant(false)
                .expiresAt(LocalDateTime.now().plusDays(4))
                .build();

        when(feedPostRepository.findById(postId)).thenReturn(Optional.of(post));
        when(feedPostRepository.countByAuthorIdAndIsImportantTrueAndIdNot(author.getId(), postId)).thenReturn(2L);

        // Toggle sin body: false -> true, expiresAt -> null
        FeedPostResponseDTO pinned = feedPostService.toggleImportant(postId, author.getEmail());
        assertThat(pinned.getIsImportant()).isTrue();
        assertThat(pinned.getExpiresAt()).isNull();

        // Idempotente: solicitar isImportant=true cuando ya está en 3/3 no debe fallar cuota
        when(feedPostRepository.countByAuthorIdAndIsImportantTrueAndIdNot(author.getId(), postId)).thenReturn(3L);
        FeedPostResponseDTO stillPinned = feedPostService.toggleImportant(postId, author.getEmail(), true);
        assertThat(stillPinned.getIsImportant()).isTrue();
        assertThat(stillPinned.getExpiresAt()).isNull();

        // Toggle sin body: true -> false, expiresAt ~ +7 días
        LocalDateTime beforeUnpin = LocalDateTime.now();
        FeedPostResponseDTO unpinned = feedPostService.toggleImportant(postId, author.getEmail());
        assertThat(unpinned.getIsImportant()).isFalse();
        assertThat(unpinned.getExpiresAt()).isAfter(beforeUnpin.plusDays(6).plusHours(23));

        // Intentar volver a destacar estando al límite -> 400
        assertThatThrownBy(() -> feedPostService.toggleImportant(postId, author.getEmail(), true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).contains("3").contains("Postulante");
                });

        // Otro usuario -> 403
        assertThatThrownBy(() -> feedPostService.toggleImportant(postId, other.getEmail()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void deletePostValidatesOwnership() {
        User author = buildUser(Role.POSTULANT, "autor@unext.pe");
        User other = buildUser(Role.POSTULANT, "otro@unext.pe");
        UUID postId = UUID.randomUUID();
        FeedPost post = FeedPost.builder()
                .id(postId)
                .author(author)
                .content("Contenido")
                .build();

        when(userRepository.findByEmail(other.getEmail())).thenReturn(Optional.of(other));
        when(userRepository.findByEmail(author.getEmail())).thenReturn(Optional.of(author));
        when(feedPostRepository.findById(postId)).thenReturn(Optional.of(post));

        assertThatThrownBy(() -> feedPostService.deletePost(postId, other.getEmail()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(feedPostRepository, never()).delete(any(FeedPost.class));

        feedPostService.deletePost(postId, author.getEmail());
        verify(feedPostRepository).delete(post);
    }

    @Test
    void purgeExpiredPostsDeletesOnlyExpiredNormalPostsReturnedByQuery() {
        FeedPost expiredNormal = FeedPost.builder()
                .id(UUID.randomUUID())
                .content("Expirado normal")
                .isImportant(false)
                .expiresAt(LocalDateTime.now().minusHours(1))
                .build();

        when(feedPostRepository.findExpiredNormalPosts(any(LocalDateTime.class)))
                .thenReturn(List.of(expiredNormal));

        feedPostService.purgeExpiredPosts();

        verify(feedPostRepository).deleteAll(List.of(expiredNormal));
        verify(feedPostRepository).flush();
    }

    @Test
    void profileQueriesPreserveIsImportantAndExpiresAtForSeparation() {
        User author = buildUser(Role.RECRUITER, "talent@corp.pe");
        stubProfileFor(author);

        FeedPost important = FeedPost.builder()
                .id(UUID.randomUUID())
                .author(author)
                .content("Fijada")
                .isImportant(true)
                .expiresAt(null)
                .createdAt(LocalDateTime.now())
                .build();
        FeedPost normal = FeedPost.builder()
                .id(UUID.randomUUID())
                .author(author)
                .content("Normal")
                .isImportant(false)
                .expiresAt(LocalDateTime.now().plusDays(7))
                .createdAt(LocalDateTime.now().minusMinutes(5))
                .build();

        when(feedPostRepository.findByAuthorIdOrderByCreatedAtDesc(author.getId()))
                .thenReturn(List.of(important, normal));
        when(feedPostRepository.findByAuthorIdAndIsImportantTrueOrderByCreatedAtDesc(author.getId()))
                .thenReturn(List.of(important));

        List<FeedPostResponseDTO> allUserPosts = feedPostService.getPostsByUser(author.getId(), author.getEmail());
        assertThat(allUserPosts).hasSize(2);
        assertThat(allUserPosts.get(0).getIsImportant()).isTrue();
        assertThat(allUserPosts.get(0).getExpiresAt()).isNull();
        assertThat(allUserPosts.get(1).getIsImportant()).isFalse();
        assertThat(allUserPosts.get(1).getExpiresAt()).isNotNull();

        List<FeedPostResponseDTO> importantOnly = feedPostService.getImportantPostsByUser(author.getId(), author.getEmail());
        assertThat(importantOnly).hasSize(1);
        assertThat(importantOnly.get(0).getIsImportant()).isTrue();
        assertThat(importantOnly.get(0).getExpiresAt()).isNull();
    }

    @Test
    void controllerEndpointsHandlePatchWithoutBodyWithBodyAndPutUpdateWithExactIsImportantJson() throws Exception {
        User author = buildUser(Role.POSTULANT, "mvc@unext.pe");
        stubProfileFor(author);

        UUID postId = UUID.randomUUID();
        FeedPost post = FeedPost.builder()
                .id(postId)
                .author(author)
                .content("Inicial")
                .isImportant(false)
                .expiresAt(LocalDateTime.now().plusDays(7))
                .build();

        when(feedPostRepository.findById(postId)).thenReturn(Optional.of(post));
        when(feedPostRepository.countByAuthorIdAndIsImportantTrueAndIdNot(author.getId(), postId)).thenReturn(0L);

        FeedPostController controller = new FeedPostController(feedPostService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(author, null, author.getAuthorities());

        // 1. PATCH sin body (alternar false -> true)
        mockMvc.perform(patch("/api/feed/{postId}/important", postId).principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isImportant").value(true))
                .andExpect(jsonPath("$.important").doesNotExist())
                .andExpect(jsonPath("$.expiresAt").doesNotExist());

        // 2. PATCH con alias {"important": false}
        mockMvc.perform(patch("/api/feed/{postId}/important", postId)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"important\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isImportant").value(false))
                .andExpect(jsonPath("$.important").doesNotExist())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty());

        // 3. PATCH con {"isImportant": true}
        mockMvc.perform(patch("/api/feed/{postId}/important", postId)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isImportant\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isImportant").value(true))
                .andExpect(jsonPath("$.important").doesNotExist());

        // 4. PUT /api/feed/{postId}
        mockMvc.perform(put("/api/feed/{postId}", postId)
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Actualizado via PUT\",\"mediaUrls\":[\"https://img.test/p.png\"],\"isImportant\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Actualizado via PUT"))
                .andExpect(jsonPath("$.mediaUrls[0]").value("https://img.test/p.png"))
                .andExpect(jsonPath("$.isImportant").value(false))
                .andExpect(jsonPath("$.important").doesNotExist());
    }
}
