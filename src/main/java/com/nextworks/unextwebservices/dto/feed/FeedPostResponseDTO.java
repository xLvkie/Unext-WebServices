package com.nextworks.unextwebservices.dto.feed;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FeedPostResponseDTO {
    private UUID id;
    private UUID authorUserId;
    private UUID authorProfileId;
    private String authorRole;
    private String authorName;
    private String authorHeadline;
    private String authorAvatarUrl;
    private Boolean isAuthorVerified;
    private String content;
    private List<String> mediaUrls;
    private int likesCount;
    private long commentsCount;
    private boolean likedByMe;

    @JsonProperty("isImportant")
    private Boolean isImportant;

    private LocalDateTime expiresAt;
    private LocalDateTime createdAt;
}