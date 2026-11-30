package com.nextworks.unextwebservices.service;

import com.nextworks.unextwebservices.dto.feed.FeedCommentRequestDTO;
import com.nextworks.unextwebservices.dto.feed.FeedCommentResponseDTO;
import com.nextworks.unextwebservices.dto.feed.FeedPostRequestDTO;
import com.nextworks.unextwebservices.dto.feed.FeedPostResponseDTO;
import com.nextworks.unextwebservices.dto.feed.FeedPostUpdateDTO;
import com.nextworks.unextwebservices.entity.*;
import com.nextworks.unextwebservices.entity.enums.Role;
import com.nextworks.unextwebservices.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FeedPostService {

    private static final int DEFAULT_TTL_DAYS = 7;

    private final FeedPostRepository feedPostRepository;
    private final FeedCommentRepository feedCommentRepository;
    private final UserRepository userRepository;
    private final PostulantProfileRepository postulantRepository;
    private final RecruiterProfileRepository recruiterRepository;
    private final InstitutionProfileRepository institutionRepository;
    private final NotificationService notificationService;

    // Límite de publicaciones importantes según el segmento
    private int getMaxImportantPostsForRole(Role role) {
        return switch (role) {
            case POSTULANT -> 3;
            case RECRUITER -> 5;
            case INSTITUTION -> 6;
        };
    }

    private String getRoleDisplayName(Role role) {
        return switch (role) {
            case POSTULANT -> "Postulante";
            case RECRUITER -> "Reclutador / Empresa";
            case INSTITUTION -> "Institución";
        };
    }

    private void validateImportantPostQuota(User user, UUID excludingPostId) {
        int maxAllowed = getMaxImportantPostsForRole(user.getRole());
        long currentImportant = excludingPostId == null
                ? feedPostRepository.countByAuthorIdAndIsImportantTrue(user.getId())
                : feedPostRepository.countByAuthorIdAndIsImportantTrueAndIdNot(user.getId(), excludingPostId);
        if (currentImportant >= maxAllowed) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Has alcanzado el límite máximo de " + maxAllowed
                            + " publicaciones importantes activas para tu segmento ("
                            + getRoleDisplayName(user.getRole())
                            + "). Desmarca una publicación importante antes de destacar otra."
            );
        }
    }

    private void applyImportantState(FeedPost post, User author, boolean targetImportant) {
        boolean currentlyImportant = Boolean.TRUE.equals(post.getIsImportant());
        if (targetImportant) {
            if (!currentlyImportant) {
                validateImportantPostQuota(author, post.getId());
            }
            post.setIsImportant(true);
            post.setExpiresAt(null);
        } else {
            post.setIsImportant(false);
            if (currentlyImportant || post.getExpiresAt() == null) {
                post.setExpiresAt(LocalDateTime.now().plusDays(DEFAULT_TTL_DAYS));
            }
        }
    }

    private List<String> sanitizeMediaUrls(List<String> mediaUrls) {
        if (mediaUrls == null) {
            return new ArrayList<>();
        }
        List<String> sanitized = new ArrayList<>();
        for (String url : mediaUrls) {
            if (url != null && !url.isBlank()) {
                sanitized.add(url.trim());
            }
        }
        return sanitized;
    }

    // 1. CREAR PUBLICACIÓN
    @Transactional
    public FeedPostResponseDTO createPost(String email, FeedPostRequestDTO request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        validateAuthorCanPublish(user);
        purgeExpiredPosts();

        boolean markImportant = Boolean.TRUE.equals(request.getIsImportant());
        if (markImportant) {
            validateImportantPostQuota(user, null);
        }

        FeedPost post = FeedPost.builder()
                .author(user)
                .content(request.getContent().trim())
                .mediaUrls(sanitizeMediaUrls(request.getMediaUrls()))
                .isImportant(markImportant)
                .expiresAt(markImportant ? null : LocalDateTime.now().plusDays(DEFAULT_TTL_DAYS))
                .build();

        FeedPost saved = feedPostRepository.saveAndFlush(post);
        return mapToDTO(saved, user.getId());
    }

    // 1B. EDITAR PUBLICACIÓN (Texto, media y/o estado importante)
    @Transactional
    public FeedPostResponseDTO updatePost(UUID postId, String email, FeedPostUpdateDTO request) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        purgeExpiredPosts();

        FeedPost post = feedPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));

        if (!post.getAuthor().getId().equals(currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tienes permiso para editar esta publicación");
        }

        if (request == null || (request.getContent() == null && request.getMediaUrls() == null && request.getIsImportant() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Debes enviar al menos un campo para actualizar la publicación");
        }

        if (request.getContent() != null) {
            String trimmed = request.getContent().trim();
            if (trimmed.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El contenido de la publicación no puede estar vacío");
            }
            post.setContent(trimmed);
        }

        if (request.getMediaUrls() != null) {
            if (post.getMediaUrls() == null) {
                post.setMediaUrls(new ArrayList<>());
            } else {
                post.getMediaUrls().clear();
            }
            post.getMediaUrls().addAll(sanitizeMediaUrls(request.getMediaUrls()));
        }

        if (request.getIsImportant() != null) {
            applyImportantState(post, currentUser, request.getIsImportant());
        } else if (Boolean.TRUE.equals(post.getIsImportant())) {
            post.setExpiresAt(null);
        }

        FeedPost saved = feedPostRepository.saveAndFlush(post);
        return mapToDTO(saved, currentUser.getId());
    }

    // 2. OBTENER EL FEED GENERAL (Purga expirados antes de listar)
    @Transactional
    public List<FeedPostResponseDTO> getGlobalFeed(String email) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        purgeExpiredPosts();

        return feedPostRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(post -> mapToDTO(post, currentUser.getId()))
                .toList();
    }

    // 3. OBTENER PUBLICACIONES DE UN USUARIO ESPECÍFICO
    @Transactional
    public List<FeedPostResponseDTO> getPostsByUser(UUID authorUserId, String currentEmail) {
        User currentUser = userRepository.findByEmail(currentEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        purgeExpiredPosts();

        return feedPostRepository.findByAuthorIdOrderByCreatedAtDesc(authorUserId)
                .stream()
                .map(post -> mapToDTO(post, currentUser.getId()))
                .toList();
    }

    // 3B. OBTENER SOLO LAS PUBLICACIONES IMPORTANTES DE UN USUARIO (Para la Card del Perfil)
    @Transactional(readOnly = true)
    public List<FeedPostResponseDTO> getImportantPostsByUser(UUID authorUserId, String currentEmail) {
        User currentUser = userRepository.findByEmail(currentEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        return feedPostRepository.findByAuthorIdAndIsImportantTrueOrderByCreatedAtDesc(authorUserId)
                .stream()
                .map(post -> mapToDTO(post, currentUser.getId()))
                .toList();
    }

    // 3C. MARCAR O DESMARCAR PUBLICACIÓN COMO IMPORTANTE (PIN / UNPIN)
    @Transactional
    public FeedPostResponseDTO toggleImportant(UUID postId, String email) {
        return toggleImportant(postId, email, null);
    }

    @Transactional
    public FeedPostResponseDTO toggleImportant(UUID postId, String email, Boolean requestedImportant) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        purgeExpiredPosts();

        FeedPost post = feedPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));

        if (!post.getAuthor().getId().equals(currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo puedes destacar tus propias publicaciones");
        }

        boolean nextState = requestedImportant != null
                ? requestedImportant
                : !Boolean.TRUE.equals(post.getIsImportant());
        applyImportantState(post, currentUser, nextState);

        FeedPost saved = feedPostRepository.saveAndFlush(post);
        return mapToDTO(saved, currentUser.getId());
    }

    // 4. DAR O QUITAR "ME GUSTA" (TOGGLE LIKE)
    @Transactional
    public FeedPostResponseDTO toggleLike(UUID postId, String email) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        FeedPost post = feedPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));

        boolean alreadyLiked = post.getLikedByUsers().stream()
                .anyMatch(u -> u.getId().equals(currentUser.getId()));

        if (alreadyLiked) {
            post.getLikedByUsers().removeIf(u -> u.getId().equals(currentUser.getId()));
        } else {
            post.getLikedByUsers().add(currentUser);
            if (!post.getAuthor().getId().equals(currentUser.getId())) {
                AuthorInfo actor = resolveAuthorData(currentUser);
                notificationService.createNotification(
                        post.getAuthor(),
                        "Nueva reacción en tu publicación",
                        actor.name() + " reaccionó a tu publicación en el feed."
                );
            }
        }

        feedPostRepository.save(post);
        return mapToDTO(post, currentUser.getId());
    }

    // 5. ELIMINAR PUBLICACIÓN
    @Transactional
    public void deletePost(UUID postId, String email) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        FeedPost post = feedPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));

        if (!post.getAuthor().getId().equals(currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tienes permiso para eliminar esta publicación");
        }

        feedPostRepository.delete(post);
    }

    // 6. AGREGAR UN COMENTARIO A UNA PUBLICACIÓN
    @Transactional
    public FeedCommentResponseDTO addComment(UUID postId, String email, FeedCommentRequestDTO request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        validateAuthorCanPublish(user);

        FeedPost post = feedPostRepository.findById(postId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));

        FeedComment comment = FeedComment.builder()
                .post(post)
                .author(user)
                .content(request.getContent().trim())
                .build();

        feedCommentRepository.save(comment);
        if (!post.getAuthor().getId().equals(user.getId())) {
            AuthorInfo actor = resolveAuthorData(user);
            notificationService.createNotification(
                    post.getAuthor(),
                    "Nuevo comentario en tu publicación",
                    actor.name() + " comentó: \"" + comment.getContent() + "\""
            );
        }
        return mapCommentToDTO(comment);
    }

    // 7. LISTAR COMENTARIOS DE UNA PUBLICACIÓN
    @Transactional(readOnly = true)
    public List<FeedCommentResponseDTO> getCommentsByPost(UUID postId) {
        if (!feedPostRepository.existsById(postId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada");
        }

        return feedCommentRepository.findByPostIdOrderByCreatedAtAsc(postId)
                .stream()
                .map(this::mapCommentToDTO)
                .toList();
    }

    // 8. ELIMINAR UN COMENTARIO
    @Transactional
    public void deleteComment(UUID commentId, String email) {
        User currentUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Usuario no encontrado"));

        FeedComment comment = feedCommentRepository.findById(commentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comentario no encontrado"));

        boolean isCommentAuthor = comment.getAuthor().getId().equals(currentUser.getId());
        boolean isPostOwner = comment.getPost().getAuthor().getId().equals(currentUser.getId());

        if (!isCommentAuthor && !isPostOwner) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tienes permiso para eliminar este comentario");
        }

        feedCommentRepository.delete(comment);
    }

    @Scheduled(cron = "0 0 * * * ?")
    @Transactional
    public void purgeExpiredPosts() {
        List<FeedPost> expired = feedPostRepository.findExpiredNormalPosts(LocalDateTime.now());
        if (!expired.isEmpty()) {
            feedPostRepository.deleteAll(expired);
            feedPostRepository.flush();
        }
    }

    /* ==========================================================
       MÉTODOS AUXILIARES PRIVADOS (Resolución Polimórfica de Autor)
       ========================================================== */
    private record AuthorInfo(UUID profileId, String name, String headline, String avatarUrl, Boolean isVerified) {}

    private AuthorInfo resolveAuthorData(User author) {
        UUID profileId = null;
        String name = author.getEmail();
        String headline = "";
        String avatarUrl = null;
        Boolean isVerified = false;

        switch (author.getRole()) {
            case POSTULANT -> {
                PostulantProfile p = postulantRepository.findByUserId(author.getId()).orElse(null);
                if (p != null) {
                    profileId = p.getId();
                    name = (p.getFirstName() + " " + p.getLastName()).trim();
                    if (p.getHeadline() != null && !p.getHeadline().isBlank()) {
                        headline = p.getHeadline();
                    } else if (Boolean.TRUE.equals(p.getIsInstitutionVerified()) && p.getCareer() != null && !p.getCareer().isBlank()) {
                        headline = (Boolean.TRUE.equals(p.getHasUniversityBase()) ? "Estudiante de " : "Egresado de ") + p.getCareer();
                    } else {
                        headline = "Talento Profesional en Unext";
                    }
                    avatarUrl = p.getAvatarUrl();
                    isVerified = Boolean.TRUE.equals(p.getIsInstitutionVerified());
                }
            }
            case RECRUITER -> {
                RecruiterProfile r = recruiterRepository.findByUserId(author.getId()).orElse(null);
                if (r != null) {
                    profileId = r.getId();
                    name = r.getCompanyName();
                    headline = (r.getIndustry() != null && !r.getIndustry().isBlank())
                            ? r.getIndustry()
                            : "Empresa Reclutadora";
                    avatarUrl = r.getCompanyLogoUrl();
                    isVerified = Boolean.TRUE.equals(r.getIsValidated()) || Boolean.TRUE.equals(r.getIsVerified());
                }
            }
            case INSTITUTION -> {
                InstitutionProfile i = institutionRepository.findByUserId(author.getId()).orElse(null);
                if (i != null) {
                    profileId = i.getId();
                    name = i.getName();
                    headline = "Institución Educativa · " + i.getDomain();
                    avatarUrl = i.getLogoUrl();
                    isVerified = Boolean.TRUE.equals(i.getIsVerified());
                }
            }
        }
        return new AuthorInfo(profileId, name, headline, avatarUrl, isVerified);
    }

    private void validateAuthorCanPublish(User user) {
        switch (user.getRole()) {
            case POSTULANT -> {
                PostulantProfile p = postulantRepository.findByUserId(user.getId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa tu perfil antes de interactuar en el feed"));
                if (!Boolean.TRUE.equals(p.getIsVerified())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tu perfil debe estar activo para interactuar");
                }
            }
            case RECRUITER -> {
                RecruiterProfile r = recruiterRepository.findByUserId(user.getId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa tu perfil de empresa antes de interactuar en el feed"));
                if (!Boolean.TRUE.equals(r.getIsVerified())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Debes verificar tu cuenta corporativa para interactuar en el feed");
                }
            }
            case INSTITUTION -> {
                InstitutionProfile i = institutionRepository.findByUserId(user.getId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa tu perfil institucional antes de interactuar en el feed"));
                if (!Boolean.TRUE.equals(i.getIsVerified())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Debes verificar tu cuenta institucional para interactuar en el feed");
                }
            }
        }
    }

    private FeedPostResponseDTO mapToDTO(FeedPost post, UUID currentUserId) {
        User author = post.getAuthor();
        AuthorInfo info = resolveAuthorData(author);

        boolean likedByMe = post.getLikedByUsers().stream()
                .anyMatch(u -> u.getId().equals(currentUserId));

        long commentsCount = feedCommentRepository.countByPostId(post.getId());
        boolean important = Boolean.TRUE.equals(post.getIsImportant());

        return FeedPostResponseDTO.builder()
                .id(post.getId())
                .authorUserId(author.getId())
                .authorProfileId(info.profileId())
                .authorRole(author.getRole().name())
                .authorName(info.name())
                .authorHeadline(info.headline())
                .authorAvatarUrl(info.avatarUrl())
                .isAuthorVerified(info.isVerified())
                .content(post.getContent())
                .mediaUrls(post.getMediaUrls() != null ? new ArrayList<>(post.getMediaUrls()) : new ArrayList<>())
                .likesCount(post.getLikedByUsers().size())
                .commentsCount(commentsCount)
                .likedByMe(likedByMe)
                .isImportant(important)
                .expiresAt(important ? null : post.getExpiresAt())
                .createdAt(post.getCreatedAt())
                .build();
    }

    private FeedCommentResponseDTO mapCommentToDTO(FeedComment comment) {
        User author = comment.getAuthor();
        AuthorInfo info = resolveAuthorData(author);

        return FeedCommentResponseDTO.builder()
                .id(comment.getId())
                .postId(comment.getPost().getId())
                .authorUserId(author.getId())
                .authorProfileId(info.profileId())
                .authorRole(author.getRole().name())
                .authorName(info.name())
                .authorHeadline(info.headline())
                .authorAvatarUrl(info.avatarUrl())
                .isAuthorVerified(info.isVerified())
                .content(comment.getContent())
                .createdAt(comment.getCreatedAt())
                .build();
    }
}