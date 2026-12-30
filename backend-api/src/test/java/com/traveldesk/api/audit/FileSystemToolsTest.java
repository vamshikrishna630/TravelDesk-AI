package com.traveldesk.api.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.traveldesk.api.audit.AuditExceptions.AuditPathTraversalException;
import com.traveldesk.api.audit.AuditExceptions.AuditWriteException;
import com.traveldesk.api.pii.PiiRedactionService;
import com.traveldesk.api.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.annotation.Annotation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSystemToolsTest {

    @TempDir
    Path tempDir;

    private ObjectMapper objectMapper;
    private PiiRedactionService piiRedactionService;
    private FileSystemTools fileSystemTools;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        piiRedactionService = new PiiRedactionService();
        fileSystemTools = new FileSystemTools(tempDir.toString(), true, piiRedactionService, objectMapper);
    }

    @Test
    void writesNonOverwritingUtf8JsonWithRestrictedPermissionsAndAllSection49Fields() throws Exception {
        AuditEventRecord event = sampleEvent("conv-100", "evt-001", "My phone 9898989898 and email a@b.com");

        Path written = fileSystemTools.writeAuditEvent(Role.EMPLOYEE, event);

        assertThat(written).isEqualTo(tempDir.resolve("EMPLOYEE").resolve("conv-100").resolve("evt-001.json"));
        assertThat(Files.exists(written)).isTrue();

        if (written.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Set<PosixFilePermission> filePerms = Files.getPosixFilePermissions(written);
            assertThat(filePerms).containsExactlyInAnyOrder(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE
            );
            Set<PosixFilePermission> dirPerms = Files.getPosixFilePermissions(written.getParent());
            assertThat(dirPerms).containsExactlyInAnyOrder(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE
            );
        }

        String rawJson = Files.readString(written);
        assertThat(rawJson)
                .contains("\"sessionId\"")
                .contains("\"requestId\"")
                .contains("\"traceId\"")
                .contains("\"actor\"")
                .contains("\"role\"")
                .contains("\"stage\"")
                .contains("\"redactedInput\"")
                .contains("\"redactedOutput\"")
                .contains("\"component\"")
                .contains("\"timing\"")
                .contains("\"modelUsage\"")
                .contains("\"retrieval\"")
                .contains("\"decision\"")
                .contains("\"status\"")
                .contains("[REDACTED_PHONE]")
                .contains("[REDACTED_EMAIL]")
                .doesNotContain("9898989898")
                .doesNotContain("a@b.com");

        AuditEventRecord readBack = fileSystemTools.readAuditEvent("EMPLOYEE", "conv-100", "evt-001");
        assertThat(readBack.eventId()).isEqualTo("evt-001");
        assertThat(readBack.decision().reasonCode()).isEqualTo("PII_REDACTED");
        assertThat(fileSystemTools.listEvents("EMPLOYEE", "conv-100")).containsExactly("evt-001");

        // Non-overwriting guarantee: second write with same eventId must fail explicitly!
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, event))
                .isInstanceOf(AuditWriteException.class)
                .hasMessageContaining("already exists");
    }

    @Test
    void blocksPathTraversalAttemptsAndUnsafeCharacters() {
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, sampleEvent("../ADMIN", "evt-1", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, sampleEvent("conv/sub", "evt-1", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, sampleEvent("conv\\sub", "evt-1", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, sampleEvent("conv-1", "..\\evil", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, sampleEvent("conv-1", "evt;rm", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(null, sampleEvent("conv-1", "evt-1", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
        assertThatThrownBy(() -> fileSystemTools.readAuditEvent("EMPLOYEE", "../../etc", "passwd"))
                .isInstanceOf(AuditPathTraversalException.class);
    }

    @Test
    void blocksSymlinkEscapeOutsideLogRoot() throws Exception {
        Path outside = Files.createTempDirectory("traveldesk-outside-");
        Path roleDir = tempDir.resolve("EMPLOYEE");
        Files.createDirectories(roleDir);
        Path symlink = roleDir.resolve("conv-sym");
        Files.createSymbolicLink(symlink, outside);

        assertThatThrownBy(() -> fileSystemTools.writeAuditEvent(Role.EMPLOYEE, sampleEvent("conv-sym", "evt-1", "hi")))
                .isInstanceOf(AuditPathTraversalException.class);
    }

    @Test
    void failsExplicitlyWhenLogRootIsUnwritable() throws Exception {
        Path blockingFile = tempDir.resolve("not-a-directory");
        Files.writeString(blockingFile, "blocker");
        FileSystemTools brokenLogger = new FileSystemTools(blockingFile.toString(), true, piiRedactionService, objectMapper);

        assertThatThrownBy(() -> brokenLogger.writeAuditEvent(Role.ADMIN, sampleEvent("conv-1", "evt-1", "hi")))
                .isInstanceOf(AuditWriteException.class);
    }

    @Test
    void securityInvariant_neverAnnotatedAsLlmOrMcpTool() {
        for (Annotation ann : FileSystemTools.class.getAnnotations()) {
            assertThat(ann.annotationType().getSimpleName()).doesNotContain("Tool");
        }
        for (var method : FileSystemTools.class.getDeclaredMethods()) {
            for (Annotation ann : method.getAnnotations()) {
                assertThat(ann.annotationType().getSimpleName()).doesNotContain("Tool");
            }
        }
    }

    @Test
    void rejectsBlankLogRootAndMissingAuditEvent() {
        assertThatThrownBy(() -> new FileSystemTools(" ", true, piiRedactionService, objectMapper))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(fileSystemTools.listEvents("ADMIN", "conv-none")).isEmpty();
        assertThatThrownBy(() -> fileSystemTools.readAuditEvent("ADMIN", "conv-none", "evt-none"))
                .isInstanceOf(AuditWriteException.class);
    }

    private AuditEventRecord sampleEvent(String convId, String eventId, String input) {
        Instant now = Instant.now();
        return new AuditEventRecord(
                eventId, convId, convId, "req-1", "trace-1", now,
                "EMP-101", "EMPLOYEE", "PII_CHECK",
                input, "Sanitized", "FileSystemToolsTest",
                new AuditEventRecord.Timing(now, now, 2L),
                new AuditEventRecord.ModelUsage("NONE", 0, 0, 0, 0),
                new AuditEventRecord.RetrievalMetadata(List.of("POL-1"), List.of("CHK-1"), List.of("2.0"), List.of(0.88), Map.of("region", "INDIA"), 0.50),
                new AuditEventRecord.Decision("SANITIZED", "PII_REDACTED", "Phone 9898989898 redacted"),
                "SUCCESS", null, List.of()
        );
    }
}
