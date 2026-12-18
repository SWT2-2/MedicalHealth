package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only MCP metadata endpoint ({@code GET /api/ai/mcp/tools}).
 *
 * <p>The actual MCP protocol endpoint ({@code /mcp}) stays on the Docker internal network; this
 * gateway-routable endpoint only tells an authenticated clinician whether the server is on and
 * which read-only tools it publishes. It never exposes a write tool because the MCP server only
 * registers {@link com.neusoft.cloudclinic.ai.mcp.MedicalMcpToolService}, which is read-only by
 * construction.</p>
 */
@RestController
@RequestMapping("/api/ai/mcp")
public class AiMcpMetaController {

    private static final Set<String> ALLOWED_ROLES = Set.of("ADMIN", "DOCTOR", "ROOT");

    private final ObjectProvider<ToolCallbackProvider> toolCallbackProviders;
    private final boolean enabled;
    private final String serverName;
    private final String version;
    private final String protocol;
    private final String endpoint;

    public AiMcpMetaController(ObjectProvider<ToolCallbackProvider> toolCallbackProviders,
            @Value("${spring.ai.mcp.server.enabled:false}") boolean enabled,
            @Value("${spring.ai.mcp.server.name:cloudclinic-his-mcp-server}") String serverName,
            @Value("${spring.ai.mcp.server.version:1.0.0}") String version,
            @Value("${spring.ai.mcp.server.protocol:STREAMABLE}") String protocol,
            @Value("${spring.ai.mcp.server.streamable-http.mcp-endpoint:/mcp}") String endpoint) {
        this.toolCallbackProviders = toolCallbackProviders;
        this.enabled = enabled;
        this.serverName = serverName;
        this.version = version;
        this.protocol = protocol;
        this.endpoint = endpoint;
    }

    @GetMapping("/tools")
    public Result<Map<String, Object>> mcpTools(@CurrentUser CurrentUserInfo currentUser) {
        requireClinicalRole(currentUser);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("enabled", enabled);
        payload.put("serverName", serverName);
        payload.put("version", version);
        payload.put("protocol", protocol);
        payload.put("endpoint", endpoint);
        payload.put("tools", enabled ? registeredTools() : List.of());
        return Result.success(payload);
    }

    /** Summarizes only the tools the MCP server really registered, never a hard-coded list. */
    private List<Map<String, Object>> registeredTools() {
        List<Map<String, Object>> tools = new ArrayList<>();
        toolCallbackProviders.orderedStream().forEach(provider -> {
            for (ToolCallback toolCallback : provider.getToolCallbacks()) {
                Map<String, Object> tool = new LinkedHashMap<>();
                tool.put("name", toolCallback.getToolDefinition().name());
                tool.put("description", toolCallback.getToolDefinition().description());
                // The MCP server only ever registers MedicalMcpToolService, whose tools are all
                // read-only wrappers; no write operation is exposed over MCP.
                tool.put("readOnly", true);
                tools.add(tool);
            }
        });
        return tools;
    }

    private void requireClinicalRole(CurrentUserInfo currentUser) {
        String role = currentUser == null ? null : currentUser.getActiveRole();
        if (role == null || !ALLOWED_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "only ADMIN, DOCTOR or ROOT roles can read MCP tool metadata");
        }
    }
}