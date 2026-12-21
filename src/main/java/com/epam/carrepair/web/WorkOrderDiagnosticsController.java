package com.epam.carrepair.web;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import com.epam.carrepair.service.dto.DiagnosticNotesRequest;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderPhotoResponse;
import com.epam.carrepair.service.storage.StoredContent;
import com.epam.carrepair.service.workorder.DiagnosticsService;
import com.epam.carrepair.service.workorder.WorkOrderPhotoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/work-orders/{id}")
@RequiredArgsConstructor
@Tag(name = "Diagnostics", description = "Diagnostic notes and photos of a work order. For an ADMIN and the MECHANIC "
		+ "assigned to the order; customers have no access. Notes and new photos are accepted until the order is Paid; "
		+ "only an ADMIN deletes a photo.")
public class WorkOrderDiagnosticsController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> PHOTO_SORT_FIELDS = Set.of("uploadedAt");
	private static final Sort PHOTO_DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "uploadedAt");

	private final DiagnosticsService diagnosticsService;
	private final WorkOrderPhotoService photoService;

	@PutMapping("/diagnostic-notes")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Replace the diagnostic notes", description = "Replaces the notes with the given text (at most "
			+ "4000 characters, surrounding whitespace removed); a blank text or null clears them. Allowed for an ADMIN and "
			+ "the assigned MECHANIC in any status before Paid. Answers with the order detail.")
	@ApiResponse(responseCode = "200", description = "Notes saved; the body is the order detail")
	@ApiResponse(responseCode = "400", description = "Notes longer than 4000 characters, or a malformed body",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "A CUSTOMER, or a MECHANIC the order is not assigned to",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is Paid, Closed or Cancelled", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse updateNotes(@PathVariable Long id, @Valid @RequestBody DiagnosticNotesRequest request) {
		return diagnosticsService.updateNotes(id, request);
	}

	@PostMapping(path = "/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Attach a photo", description = "Multipart form with one part named 'file': a PNG, JPEG or WebP "
			+ "image of at most 5 MB. The type is recognised from the bytes; the client file name and content type are "
			+ "ignored. For an ADMIN and the assigned MECHANIC, until the order is Paid.")
	@ApiResponse(responseCode = "201", description = "Photo stored; the body is its metadata")
	@ApiResponse(responseCode = "400", description = "Missing, empty or not a supported image",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "A CUSTOMER, or a MECHANIC the order is not assigned to",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is Paid, Closed or Cancelled", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "413", description = "File larger than the limit", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderPhotoResponse upload(@PathVariable Long id, @RequestParam("file") MultipartFile file) throws IOException {
		try (InputStream content = file.getInputStream()) {
			return photoService.upload(id, content);
		}
	}

	@GetMapping("/photos")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "List the photos of an order", description = "Paged metadata, newest first (sort by uploadedAt, "
			+ "default uploadedAt,desc). For an ADMIN and the assigned MECHANIC.")
	@ApiResponse(responseCode = "200", description = "A page of photo metadata")
	@ApiResponse(responseCode = "400", description = "Invalid paging or sort parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "A CUSTOMER, or a MECHANIC the order is not assigned to",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<WorkOrderPhotoResponse> listPhotos(@PathVariable Long id, @RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
		return photoService.list(id, PageRequests.of(page, size, sort, PHOTO_SORT_FIELDS, PHOTO_DEFAULT_SORT));
	}

	@GetMapping("/photos/{photoId}")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Download a photo", description = "The image exactly as uploaded, with the content type fixed by "
			+ "the server (image/png, image/jpeg or image/webp). For an ADMIN and the assigned MECHANIC.")
	@ApiResponse(responseCode = "200", description = "The photo", content = {@Content(mediaType = "image/png"),
			@Content(mediaType = "image/jpeg"), @Content(mediaType = "image/webp")})
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "A CUSTOMER, or a MECHANIC the order is not assigned to",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only), or no such photo on this order",
			content = @Content(mediaType = PROBLEM_JSON))
	public ResponseEntity<byte[]> downloadPhoto(@PathVariable Long id, @PathVariable Long photoId) {
		StoredContent photo = photoService.read(id, photoId);
		// The type is the server's, the browser may not guess another one, and the sandbox policy stops scripts
		// even if the file is opened directly.
		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType(photo.contentType()))
				.contentLength(photo.bytes().length)
				.header("X-Content-Type-Options", "nosniff")
				.header("Content-Security-Policy", "default-src 'none'; sandbox")
				.header("Content-Disposition", "inline")
				.body(photo.bytes());
	}

	@DeleteMapping("/photos/{photoId}")
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete a photo", description = "Removes the photo and, once that has committed, its file. ADMIN "
			+ "only, in any status.")
	@ApiResponse(responseCode = "204", description = "Photo deleted")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order, or no such photo on this order",
			content = @Content(mediaType = PROBLEM_JSON))
	public void deletePhoto(@PathVariable Long id, @PathVariable Long photoId) {
		photoService.delete(id, photoId);
	}

}
