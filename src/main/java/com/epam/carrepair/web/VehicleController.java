package com.epam.carrepair.web;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import com.epam.carrepair.service.VehiclePhotoService;
import com.epam.carrepair.service.VehicleService;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.VehicleRequest;
import com.epam.carrepair.service.dto.VehicleResponse;
import com.epam.carrepair.service.dto.WorkOrderResponse;
import com.epam.carrepair.service.workorder.WorkOrderQueryService;
import com.epam.carrepair.service.storage.StoredContent;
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
@RequestMapping("/api/vehicles")
@RequiredArgsConstructor
@Tag(name = "Vehicles", description = "Vehicles and ownership transfer (ADMIN writes; a CUSTOMER reads own vehicles)")
public class VehicleController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> SORT_FIELDS = Set.of("id", "make", "model", "modelYear", "vin", "licensePlate",
			"mileage");
	private static final Sort DEFAULT_SORT = Sort.by("id");

	private final VehicleService vehicleService;
	private final VehiclePhotoService photoService;
	private final WorkOrderQueryService queryService;

	@PostMapping
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a vehicle", description = "The owner must exist and not be deleted. The VIN and the "
			+ "plate are stored upper-case; the VIN is unique across all vehicles, deleted ones included.")
	@ApiResponse(responseCode = "201", description = "Vehicle created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown owner", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Owner is deleted, or the VIN is taken (also by a deleted vehicle)",
			content = @Content(mediaType = PROBLEM_JSON))
	public VehicleResponse create(@Valid @RequestBody VehicleRequest request) {
		return vehicleService.create(request);
	}

	@GetMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
	@Operation(summary = "List vehicles", description = "Paged; soft-deleted vehicles are not listed. An ADMIN sees all "
			+ "vehicles and may filter by customerId; a CUSTOMER sees only the vehicles they own now. Sort by id, make, "
			+ "model, modelYear, vin, licensePlate or mileage (default id).")
	@ApiResponse(responseCode = "200", description = "A page of vehicles")
	@ApiResponse(responseCode = "400", description = "Invalid paging parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a MECHANIC, or a CUSTOMER asking for another customer",
			content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<VehicleResponse> list(@RequestParam(required = false) Long customerId,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
			@RequestParam(required = false) String sort) {
		return vehicleService.list(customerId, PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
	@Operation(summary = "Get a vehicle", description = "An ADMIN also gets a soft-deleted vehicle, with deleted=true. A "
			+ "CUSTOMER gets only a live vehicle they own now; for any other id, including unknown ones, the answer is "
			+ "403, so a customer cannot find out whether another customer's vehicle exists.")
	@ApiResponse(responseCode = "200", description = "The vehicle")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a MECHANIC, or a CUSTOMER who does not own the vehicle",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown vehicle (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public VehicleResponse get(@PathVariable Long id) {
		return vehicleService.get(id);
	}

	@GetMapping("/{id}/work-orders")
	@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
	@Operation(summary = "List the work orders of a vehicle", description = "The job history of the vehicle, newest "
			+ "intake first. An ADMIN gets every order of the vehicle whoever it was placed under (each shows its "
			+ "customer), also when the vehicle or a customer was soft-deleted. A CUSTOMER must own the vehicle now, "
			+ "otherwise the answer is 403 (also for unknown and deleted vehicles), and sees only the orders placed under "
			+ "them, in the variant without diagnostic notes, so a new owner never sees a previous owner's orders. "
			+ WorkOrderPaging.SORT_DESCRIPTION)
	@ApiResponse(responseCode = "200", description = "A page of work orders")
	@ApiResponse(responseCode = "400", description = "Invalid paging parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a MECHANIC, or a CUSTOMER who does not own the vehicle",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown vehicle (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<WorkOrderResponse> workOrders(@PathVariable Long id, @RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
		return queryService.listForVehicle(id, WorkOrderPaging.of(page, size, sort));
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Update a vehicle", description = "Replaces the editable fields of a vehicle that is not deleted. "
			+ "A customerId that differs from the current owner transfers the vehicle to that customer, who must exist "
			+ "and not be deleted; existing work orders stay under the customer they were placed under.")
	@ApiResponse(responseCode = "200", description = "Vehicle updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown vehicle or new owner", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Vehicle or new owner is deleted, or the VIN is taken",
			content = @Content(mediaType = PROBLEM_JSON))
	public VehicleResponse update(@PathVariable Long id, @Valid @RequestBody VehicleRequest request) {
		return vehicleService.update(id, request);
	}

	@DeleteMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete a vehicle", description = "Soft-delete: the vehicle is hidden from lists and its VIN "
			+ "stays reserved; its work orders stay readable. Deleting a vehicle that is already deleted succeeds and "
			+ "changes nothing.")
	@ApiResponse(responseCode = "204", description = "Vehicle deleted")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown vehicle", content = @Content(mediaType = PROBLEM_JSON))
	public void delete(@PathVariable Long id) {
		vehicleService.delete(id);
	}

	@PutMapping(path = "/{id}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Attach or replace the photo of a vehicle", description = "Multipart form with one part named "
			+ "'file': a PNG, JPEG or WebP image of at most 5 MB. The type is recognised from the bytes, the client file "
			+ "name and content type are ignored. The previous photo is replaced.")
	@ApiResponse(responseCode = "204", description = "Photo stored")
	@ApiResponse(responseCode = "400", description = "Missing, empty or not a supported image",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown vehicle", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The vehicle is deleted", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "413", description = "File larger than the limit", content = @Content(mediaType = PROBLEM_JSON))
	public void putPhoto(@PathVariable Long id, @RequestParam("file") MultipartFile file) throws IOException {
		try (InputStream content = file.getInputStream()) {
			photoService.replace(id, content);
		}
	}

	@GetMapping("/{id}/photo")
	@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
	@Operation(summary = "Download the photo of a vehicle", description = "The image exactly as uploaded, with the content "
			+ "type fixed by the server (image/png, image/jpeg or image/webp). The same access rules as for the vehicle: "
			+ "an ADMIN, or the CUSTOMER who owns it now.")
	@ApiResponse(responseCode = "200", description = "The photo", content = {@Content(mediaType = "image/png"),
			@Content(mediaType = "image/jpeg"), @Content(mediaType = "image/webp")})
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a MECHANIC, or a CUSTOMER who does not own the vehicle",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown vehicle (ADMIN only), or the vehicle has no photo",
			content = @Content(mediaType = PROBLEM_JSON))
	public ResponseEntity<byte[]> getPhoto(@PathVariable Long id) {
		StoredContent photo = photoService.read(id);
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

}
