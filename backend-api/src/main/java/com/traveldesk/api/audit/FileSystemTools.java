package com.traveldesk.api.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.traveldesk.api.audit.AuditExceptions.AuditPathTraversalException;
import com.traveldesk.api.audit.AuditExceptions.AuditWriteException;
import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.pii.PiiRedactionService.RedactionResult;
import com.traveldesk.api.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * FR-030: Application-controlled Java audit logging service.
 *
 * SECURITY INVARIANT: This class MUST NEVER be annotated with @Tool or @McpTool
 * and MUST NEVER be exposed to any LLM or MCP server tool registry.
 *
 * Persists every turn (normal, blocked, fallback, failed) as a new, non-overwriting
 * UTF-8 JSON file under:
 *   <logRoot>/<AuthenticatedRole>/<conversationId>/<eventId>.json
 * where logRoot defaults to C:\TravelDeskAI\logs on Windows and is configurable
 * via TRAVELDESK_AUDIT_LOG_ROOT / traveldesk.audit.log-root.
 */
@Service
public class FileSystemTools {

    private static final Logger log = LoggerFactory.getLogger(FileSystemTools.class);
    private static final Pattern SAFE_SEGMENT = Pattern.compile("^[A-Za-z0-9_-]{1,128}$");
    private static final Set<PosixFilePermission> DIR_PERMS = PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE_PERMS = PosixFilePermissions.fromString("rw-------");

    private final Path logRoot;
    private final boolean enforcePosixPermissions;
    private final PiiRedactionService piiRedactionService;
    private final ObjectMapper objectMapper;

    public FileSystemTools(
            @Value("${traveldesk.audit.log-root:C:\\TravelDeskAI\\logs}") String logRootProperty,
            @Value("${traveldesk.audit.enforce-posix-permissions:true}") boolean enforcePosixPermissions,
            PiiRedactionService piiRedactionService,
            ObjectMapper objectMapper
    ) {
        if (logRootProperty == null || logRootProperty.isBlank()) {
            throw new IllegalArgumentException("traveldesk.audit.log-root must not be blank");
        }
        this.logRoot = Paths.get(logRootProperty.trim()).toAbsolutePath().normalize();
        this.enforcePosixPermissions = enforcePosixPermissions;
        this.piiRedactionService = piiRedactionService;
        this.objectMapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
    }

    public Path getLogRoot() {
        return logRoot;
    }

    /**
     * Atomically writes a new, non-overwriting UTF-8 JSON audit event file.
     * Throws AuditPathTraversalException on unsafe path segments and AuditWriteException on any I/O failure.
     */
    public Path writeAuditEvent(Role authenticatedRole, AuditEventRecord event) {
        if (authenticatedRole == null) {
            throw new AuditPathTraversalException("AuthenticatedRole is required for audit logging");
        }
        if (event == null) {
            throw new IllegalArgumentException("AuditEventRecord is required");
        }

        String roleSegment = validateSegment("role", authenticatedRole.logFolderName());
        String conversationSegment = validateSegment("conversationId", event.conversationId());
        String eventSegment = validateSegment("eventId", event.eventId());

        Path targetFile = resolveSafeTarget(roleSegment, conversationSegment, eventSegment + ".json");
        Path parentDir = targetFile.getParent();

        try {
            ensureDirectoryWithRestrictedPerms(logRoot);
            ensureDirectoryWithRestrictedPerms(logRoot.resolve(roleSegment));
            ensureDirectoryWithRestrictedPerms(parentDir);

            // Symlink escape defense-in-depth after directory resolution
            Path realRoot = logRoot.toRealPath();
            Path realParent = parentDir.toRealPath();
            if (!realParent.startsWith(realRoot)) {
                throw new AuditPathTraversalException("Resolved audit directory escapes configured log root");
            }
            if (Files.isSymbolicLink(targetFile)) {
                throw new AuditPathTraversalException("Audit target must not be a symbolic link");
            }

            AuditEventRecord sanitized = sanitizeEvent(event, roleSegment);
            byte[] jsonBytes = objectMapper.writeValueAsString(sanitized).getBytes(StandardCharsets.UTF_8);

            // CREATE_NEW guarantees non-overwriting atomic file creation.
            Files.write(targetFile, jsonBytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            applyPosixPermissions(targetFile, FILE_PERMS);
            return targetFile;
        } catch (AuditPathTraversalException ex) {
            throw ex;
        } catch (FileAlreadyExistsException ex) {
            log.error("Refusing to overwrite existing audit log file: {}", targetFile);
            throw new AuditWriteException("Audit event file already exists (non-overwriting enforced): " + eventSegment, ex);
        } catch (IOException ex) {
            log.error("Failed to persist audit event {} under {}: {}", eventSegment, parentDir, ex.getMessage());
            throw new AuditWriteException("Audit log write failed for eventId=" + eventSegment + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Reads back a specific audit event JSON file with strict path traversal checks.
     */
    public AuditEventRecord readAuditEvent(String roleName, String conversationId, String eventId) {
        String roleSegment = validateSegment("role", Role.parseStrict(roleName).logFolderName());
        String conversationSegment = validateSegment("conversationId", conversationId);
        String eventSegment = validateSegment("eventId", eventId);
        Path targetFile = resolveSafeTarget(roleSegment, conversationSegment, eventSegment + ".json");
        try {
            if (!Files.exists(targetFile)) {
                throw new AuditWriteException("Audit event not found: " + eventSegment);
            }
            Path realRoot = logRoot.toRealPath();
            Path realFile = targetFile.toRealPath();
            if (!realFile.startsWith(realRoot)) {
                throw new AuditPathTraversalException("Audit file resolves outside configured log root");
            }
            String content = Files.readString(realFile, StandardCharsets.UTF_8);
            return objectMapper.readValue(content, AuditEventRecord.class);
        } catch (AuditPathTraversalException | AuditWriteException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new AuditWriteException("Failed to read audit event " + eventSegment, ex);
        }
    }

    /**
     * Lists event IDs recorded under <logRoot>/<role>/<conversationId>.
     */
    public List<String> listEvents(String roleName, String conversationId) {
        String roleSegment = validateSegment("role", Role.parseStrict(roleName).logFolderName());
        String conversationSegment = validateSegment("conversationId", conversationId);
        Path dir = resolveSafeTarget(roleSegment, conversationSegment, null);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files
                    .filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .map(name -> name.substring(0, name.length() - 5))
                    .sorted()
                    .toList();
        } catch (IOException ex) {
            throw new AuditWriteException("Failed to list audit events for conversation " + conversationSegment, ex);
        }
    }

    public String validateSegment(String fieldName, String value) {
        if (value == null || value.isBlank()) {
            throw new AuditPathTraversalException("Audit path segment '" + fieldName + "' must not be blank");
        }
        if (value.contains("..") || value.contains("/") || value.contains("\\") || value.indexOf('\0') >= 0) {
            throw new AuditPathTraversalException("Path traversal blocked in segment '" + fieldName + "'");
        }
        if (!SAFE_SEGMENT.matcher(value).matches()) {
            throw new AuditPathTraversalException(
                    "Invalid characters in audit path segment '" + fieldName + "' (allowed: A-Z a-z 0-9 _ -)");
        }
        return value;
    }

    private Path resolveSafeTarget(String roleSegment, String conversationSegment, String fileName) {
        Path resolved = logRoot.resolve(roleSegment).resolve(conversationSegment);
        if (fileName != null) {
            resolved = resolved.resolve(fileName);
        }
        Path normalized = resolved.toAbsolutePath().normalize();
        if (!normalized.startsWith(logRoot)) {
            throw new AuditPathTraversalException("Resolved audit path escapes configured log root");
        }
        return normalized;
    }

    private void ensureDirectoryWithRestrictedPerms(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            Files.createDirectories(dir);
            applyPosixPermissions(dir, DIR_PERMS);
        }
    }

    private void applyPosixPermissions(Path path, Set<PosixFilePermission> perms) {
        if (!enforcePosixPermissions) {
            return;
        }
        try {
            if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(path, perms);
            }
        } catch (UnsupportedOperationException | IOException ex) {
            log.debug("Could not apply POSIX permissions to {}: {}", path, ex.getMessage());
        }
    }

    /**
     * Defense-in-depth PII scrubbing immediately prior to JSON persistence.
     */
    private AuditEventRecord sanitizeEvent(AuditEventRecord event, String roleSegment) {
        Set<String> tokens = new LinkedHashSet<>();
        if (event.redactionsApplied() != null) {
            tokens.addAll(event.redactionsApplied());
        }

        RedactionResult inRes = piiRedactionService.redact(event.redactedInput());
        tokens.addAll(inRes.detectedTokens());

        RedactionResult outRes = piiRedactionService.redact(event.redactedOutput());
        tokens.addAll(outRes.detectedTokens());

        String safeActor = event.actor() != null ? piiRedactionService.redact(event.actor()).redactedText() : "anonymous";
        String safeError = event.error() != null ? piiRedactionService.redact(event.error()).redactedText() : null;

        AuditEventRecord.Decision safeDecision = null;
        if (event.decision() != null) {
            RedactionResult notesRes = piiRedactionService.redact(event.decision().policyNotes());
            tokens.addAll(notesRes.detectedTokens());
            safeDecision = new AuditEventRecord.Decision(
                    event.decision().outcome(),
                    event.decision().reasonCode(),
                    notesRes.redactedText()
            );
        }

        AuditEventRecord.RetrievalMetadata safeRetrieval = event.retrieval() != null
                ? new AuditEventRecord.RetrievalMetadata(
                event.retrieval().documentIds() != null ? event.retrieval().documentIds() : List.of(),
                event.retrieval().chunkIds() != null ? event.retrieval().chunkIds() : List.of(),
                event.retrieval().versions() != null ? event.retrieval().versions() : List.of(),
                event.retrieval().similarityScores() != null ? event.retrieval().similarityScores() : List.of(),
                event.retrieval().filters() != null ? scrubStringMap(event.retrieval().filters()) : Map.of(),
                event.retrieval().minSimilarity()
        )
                : AuditEventRecord.RetrievalMetadata.none();

        return new AuditEventRecord(
                event.eventId(),
                event.conversationId(),
                event.sessionId(),
                event.requestId(),
                event.traceId(),
                event.timestamp(),
                safeActor,
                roleSegment,
                event.stage(),
                inRes.redactedText(),
                outRes.redactedText(),
                event.component(),
                event.timing(),
                event.modelUsage() != null ? event.modelUsage() : AuditEventRecord.ModelUsage.none(),
                safeRetrieval,
                safeDecision,
                event.status(),
                safeError,
                new ArrayList<>(tokens)
        );
    }

    private Map<String, String> scrubStringMap(Map<String, String> raw) {
        return raw.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                Map.Entry::getKey,
                e -> piiRedactionService.redact(e.getValue()).redactedText()
        ));
    }
}
