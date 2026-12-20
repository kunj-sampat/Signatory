package com.signatory.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.config.AppProperties;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.dashboard.DashboardService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OllamaChatService implements ChatService {

    private static final Logger log = LoggerFactory.getLogger(OllamaChatService.class);

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final DashboardService dashboardService;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final HttpClient httpClient;

    public OllamaChatService(
            AppProperties properties,
            ObjectMapper objectMapper,
            DashboardService dashboardService,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.dashboardService = dashboardService;
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public boolean isConfigured() {
        return properties.ai().enabled()
                && properties.ai().ollamaBaseUrl() != null
                && !properties.ai().ollamaBaseUrl().isBlank()
                && properties.ai().ollamaModel() != null
                && !properties.ai().ollamaModel().isBlank();
    }

    @Override
    public String activeModel() {
        return properties.ai().ollamaModel();
    }

    @Override
    @Transactional(readOnly = true)
    public ChatReply ask(String message, UUID contractId, List<ChatTurn> history) {
        if (!isConfigured()) {
            return new ChatReply(
                    false,
                    activeModel(),
                    "AI assistant is not configured yet. To enable Signatory Assistant, set `AI_ENABLED=true`, `OLLAMA_BASE_URL`, and `OLLAMA_MODEL` in `backend/.env` and restart the backend.",
                    "AI_NOT_CONFIGURED"
            );
        }

        UserPrincipal current = SecurityUtils.currentUser();
        String workspaceContext = buildWorkspaceContext(current, contractId);

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", workspaceContext));

        if (history != null) {
            int start = Math.max(0, history.size() - 8);
            for (int i = start; i < history.size(); i++) {
                ChatTurn t = history.get(i);
                if (t != null && t.content() != null && !t.content().isBlank()) {
                    String role = "assistant".equalsIgnoreCase(t.role()) ? "assistant" : "user";
                    messages.add(Map.of("role", role, "content", t.content().trim()));
                }
            }
        }
        messages.add(Map.of("role", "user", "content", message.trim()));

        try {
            String baseUrl = properties.ai().ollamaBaseUrl().replaceAll("/+$", "");
            String payload = objectMapper.writeValueAsString(Map.of(
                    "model", activeModel(),
                    "messages", messages,
                    "stream", false
            ));

            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/chat"))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                return new ChatReply(
                        true,
                        activeModel(),
                        "The AI service returned HTTP " + res.statusCode() + ". Please verify Ollama is running and model `" + activeModel() + "` is pulled.",
                        "AI_UPSTREAM_ERROR"
                );
            }

            JsonNode root = objectMapper.readTree(res.body());
            String content = root.path("message").path("content").asText("").trim();
            if (content.isEmpty()) {
                content = root.path("response").asText("").trim();
            }
            return new ChatReply(true, activeModel(), content, "OK");
        } catch (Exception ex) {
            log.warn("Ollama chat failed: {}", ex.getMessage());
            return new ChatReply(
                    true,
                    activeModel(),
                    "Could not reach Ollama at `" + properties.ai().ollamaBaseUrl() + "`. Please check that Ollama is running.",
                    "AI_UNREACHABLE"
            );
        }
    }

    private String buildWorkspaceContext(UserPrincipal user, UUID contractId) {
        DashboardService.DashboardResponse dash = dashboardService.getDashboard();
        var k = dash.kpis();

        StringBuilder sb = new StringBuilder();
        sb.append("You are Signatory Assistant, an enterprise Contract Lifecycle Management assistant.\n");
        sb.append("Answer concisely and accurately using ONLY the live workspace facts below. Do not invent contract dates or numbers.\n");
        sb.append("Current user: ").append(user.fullName()).append(" (Role: ").append(user.role()).append(")\n");
        sb.append("Portfolio stats: ")
                .append(k.activeContractsCount()).append(" active of ").append(k.totalContractsCount()).append(" live contracts, ")
                .append(k.expiringSoonCount()).append(" expiring soon, ")
                .append(k.expiredCount()).append(" expired, ")
                .append(k.pendingApprovalCount()).append(" pending approvals, ")
                .append(k.openObligationsCount()).append(" open obligations (").append(k.overdueObligationsCount()).append(" overdue).\n");

        if (!dash.deadlines().isEmpty()) {
            sb.append("Upcoming deadlines:\n");
            for (var d : dash.deadlines()) {
                sb.append("- [").append(d.itemType()).append("] ").append(d.title())
                        .append(" | Owner: ").append(d.ownerName())
                        .append(" | Due: ").append(d.dueDate())
                        .append(" | Status: ").append(d.status()).append("\n");
            }
        }

        if (contractId != null) {
            contractRepository.findByIdAndCompanyId(contractId, user.companyId()).ifPresent(c -> {
                sb.append("\nFocused contract:\n")
                        .append("Number: ").append(c.getContractNumber()).append("\n")
                        .append("Title: ").append(c.getTitle()).append("\n")
                        .append("Type: ").append(c.getContractType()).append(" | Status: ").append(c.getStatus()).append("\n")
                        .append("Value: ").append(c.getCurrency()).append(" ").append(c.getContractValue()).append("\n")
                        .append("Expiry: ").append(c.getExpiryDate()).append(" | Renewal: ").append(c.getRenewalDate()).append("\n");
                if (c.getSummary() != null) {
                    sb.append("Summary: ").append(c.getSummary()).append("\n");
                }
                if (c.getCurrentVersionId() != null) {
                    versionRepository.findByIdAndCompanyId(c.getCurrentVersionId(), user.companyId())
                            .map(ContractVersion::getExtractedText)
                            .filter(t -> t != null && !t.isBlank())
                            .ifPresent(t -> {
                                String excerpt = t.length() > 4500 ? t.substring(0, 4500) : t;
                                sb.append("Document excerpt:\n").append(excerpt).append("\n");
                            });
                }
            });
        }
        return sb.toString();
    }
}
