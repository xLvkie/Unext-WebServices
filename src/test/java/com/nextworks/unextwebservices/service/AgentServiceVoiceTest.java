package com.nextworks.unextwebservices.service;

import com.nextworks.unextwebservices.agent.tools.AgentRuleGuard;
import com.nextworks.unextwebservices.agent.tools.InstitutionTools;
import com.nextworks.unextwebservices.agent.tools.PostulantTools;
import com.nextworks.unextwebservices.agent.tools.RecruiterTools;
import com.nextworks.unextwebservices.entity.User;
import com.nextworks.unextwebservices.entity.enums.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class AgentServiceVoiceTest {

    @Mock private ChatClient chatClient;
    @Mock private ChatClient statelessChatClient;
    @Mock private ProfileService profileService;
    @Mock private RagContextService ragContextService;
    @Mock private PostulantTools postulantTools;
    @Mock private RecruiterTools recruiterTools;
    @Mock private InstitutionTools institutionTools;

    private AgentService createService(boolean voiceEnabled, String apiKey) {
        return new AgentService(
                chatClient,
                statelessChatClient,
                profileService,
                ragContextService,
                new AgentRuleGuard(),
                postulantTools,
                recruiterTools,
                institutionTools,
                voiceEnabled,
                apiKey,
                "gemini-3.5-flash-lite"
        );
    }

    @Test
    void normalizeAudioMimeTypeStripsCodecParametersAndMapsAliases() {
        AgentService service = createService(true, "test-key");

        assertThat(service.normalizeAudioMimeType("audio/webm;codecs=opus", "voz.webm"))
                .isEqualTo("audio/webm");
        assertThat(service.normalizeAudioMimeType("audio/ogg; codecs=opus", "voz.ogg"))
                .isEqualTo("audio/ogg");
        assertThat(service.normalizeAudioMimeType("audio/mp4", "voz.mp4"))
                .isEqualTo("audio/mp4");
        assertThat(service.normalizeAudioMimeType("audio/x-wav", "voz.wav"))
                .isEqualTo("audio/wav");
        assertThat(service.normalizeAudioMimeType("application/octet-stream", "grabacion.webm"))
                .isEqualTo("audio/webm");

        assertThatThrownBy(() -> service.normalizeAudioMimeType("audio/mpeg", "cancion.mp3"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void transcribeAndChatValidatesEnabledFlagEmptyFileAndMaxSize() {
        User user = User.builder().id(UUID.randomUUID()).email("alum@unext.pe").role(Role.POSTULANT).build();
        MockMultipartFile validSmallAudio = new MockMultipartFile(
                "audio", "voz.webm", "audio/webm;codecs=opus", new byte[]{1, 2, 3});

        AgentService disabledService = createService(false, "test-key");
        assertThatThrownBy(() -> disabledService.transcribeAndChat(user, validSmallAudio))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        AgentService enabledService = createService(true, "test-key");
        MockMultipartFile emptyAudio = new MockMultipartFile(
                "audio", "vacio.webm", "audio/webm", new byte[0]);
        assertThatThrownBy(() -> enabledService.transcribeAndChat(user, emptyAudio))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        byte[] overLimit = new byte[(10 * 1024 * 1024) + 1];
        MockMultipartFile oversizedAudio = new MockMultipartFile(
                "audio", "grande.webm", "audio/webm", overLimit);
        assertThatThrownBy(() -> enabledService.transcribeAndChat(user, oversizedAudio))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
