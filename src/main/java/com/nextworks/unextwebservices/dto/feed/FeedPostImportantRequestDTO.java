package com.nextworks.unextwebservices.dto.feed;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
public class FeedPostImportantRequestDTO {
    @JsonProperty("isImportant")
    @JsonAlias("important")
    private Boolean isImportant;
}
