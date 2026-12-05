package com.cogniforge.evidence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE;
import static org.springframework.http.HttpStatus.UNSUPPORTED_MEDIA_TYPE;

// Evidence files on disk, in a configured directory outside the source tree.
// The stored name is a random UUID chosen here, so the uploader's file name never reaches the file system.
@Component
public class EvidenceFileStore {

    public record StoredFile(String storedName, String fileName, String contentType, long size) {}

    // Allowed extensions and the content type served on download. The client's content type is ignored.
    static final Map<String, String> TYPES = Map.of(
            "pdf", "application/pdf",
            "png", "image/png",
            "csv", "text/csv",
            "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private static final byte[] ZIP = {'P', 'K', 3, 4};

    private final Path root;
    private final long maxBytes;

    public EvidenceFileStore(@Value("${app.evidence.storage-dir}") String dir,
                             @Value("${app.evidence.max-file-size:25MB}") DataSize maxSize) {
        this.root = Paths.get(dir).toAbsolutePath().normalize();
        this.maxBytes = maxSize.toBytes();
    }

    public StoredFile save(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose a file to upload");
        }
        if (file.getSize() > maxBytes) {
            throw new ResponseStatusException(PAYLOAD_TOO_LARGE, "The file is larger than the upload limit");
        }
        String fileName = displayName(file.getOriginalFilename());
        String ext = extension(fileName);
        String contentType = TYPES.get(ext);
        if (contentType == null) {
            throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE, "Allowed file types: PDF, PNG, CSV, XLSX, DOCX");
        }
        try {
            if (!contentMatches(ext, file)) {
                throw new ResponseStatusException(UNSUPPORTED_MEDIA_TYPE, "The file content does not match its type");
            }
            Files.createDirectories(root);
            String storedName = UUID.randomUUID() + "." + ext;
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, resolve(storedName));
            }
            return new StoredFile(storedName, fileName, contentType, file.getSize());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store evidence file", e);
        }
    }

    public Resource load(String storedName) {
        Path path = resolve(storedName);
        if (!Files.isRegularFile(path)) {
            throw new ResponseStatusException(NOT_FOUND, "File not found");
        }
        return new PathResource(path);
    }

    public void delete(String storedName) {
        if (storedName == null) {
            return;
        }
        try {
            Files.deleteIfExists(resolve(storedName));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete evidence file", e);
        }
    }

    // Stored names come from this class, but check anyway that the path stays inside the root.
    private Path resolve(String storedName) {
        Path path = root.resolve(storedName).normalize();
        if (!path.getParent().equals(root)) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid file name");
        }
        return path;
    }

    // The last path segment of the client's name, without control characters. Used only for display and download.
    static String displayName(String original) {
        String name = original == null ? "" : original;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = name.replaceAll("[\\p{Cntrl}\"]", "").trim();
        if (name.length() > 255) {
            name = name.substring(name.length() - 255);
        }
        return name.isEmpty() ? "evidence" : name;
    }

    private static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    // A light check of the first bytes, so a renamed executable is not accepted as a PDF.
    private static boolean contentMatches(String ext, MultipartFile file) throws IOException {
        byte[] head;
        try (InputStream in = file.getInputStream()) {
            head = in.readNBytes(8192);
        }
        return switch (ext) {
            case "pdf" -> startsWith(head, PDF);
            case "png" -> startsWith(head, PNG);
            case "xlsx", "docx" -> startsWith(head, ZIP);
            case "csv" -> {
                for (byte b : head) {
                    if (b == 0) {
                        yield false;
                    }
                }
                yield true;
            }
            default -> false;
        };
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        return data.length >= prefix.length && Arrays.equals(data, 0, prefix.length, prefix, 0, prefix.length);
    }
}
