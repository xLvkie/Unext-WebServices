package com.nextworks.unextwebservices.repository;

import com.nextworks.unextwebservices.entity.FeedPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface FeedPostRepository extends JpaRepository<FeedPost, UUID> {
    // Feed general: del más reciente al más antiguo
    List<FeedPost> findAllByOrderByCreatedAtDesc();

    // Publicaciones de un usuario específico (para ver en su perfil)
    List<FeedPost> findByAuthorIdOrderByCreatedAtDesc(UUID authorUserId);

    // Publicaciones importantes fijadas por un usuario (para la card lateral de su perfil)
    @Query("SELECT p FROM FeedPost p WHERE p.author.id = :authorUserId AND p.isImportant = true ORDER BY p.createdAt DESC")
    List<FeedPost> findByAuthorIdAndIsImportantTrueOrderByCreatedAtDesc(@Param("authorUserId") UUID authorUserId);

    // Contador para validar el límite según el rol (Postulante: 3, Reclutador: 5, Institución: 6)
    @Query("SELECT COUNT(p) FROM FeedPost p WHERE p.author.id = :authorUserId AND p.isImportant = true")
    long countByAuthorIdAndIsImportantTrue(@Param("authorUserId") UUID authorUserId);

    @Query("SELECT COUNT(p) FROM FeedPost p WHERE p.author.id = :authorUserId AND p.isImportant = true AND p.id <> :postId")
    long countByAuthorIdAndIsImportantTrueAndIdNot(@Param("authorUserId") UUID authorUserId, @Param("postId") UUID postId);

    // Busca las publicaciones normales cuyo tiempo de vida ya expiró para eliminarlas con cascada JPA
    @Query("SELECT p FROM FeedPost p WHERE (p.isImportant = false OR p.isImportant IS NULL) AND p.expiresAt IS NOT NULL AND p.expiresAt <= :now")
    List<FeedPost> findExpiredNormalPosts(@Param("now") LocalDateTime now);
}