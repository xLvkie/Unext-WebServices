package com.nextworks.unextwebservices.dto.feed;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

@Data
public class FeedPostUpdateDTO {
    private String content;
    private List<String> mediaUrls;

    @JsonProperty("isImportant")
    @JsonAlias("important")
    private Boolean isImportant;
}
