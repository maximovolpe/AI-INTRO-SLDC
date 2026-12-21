package com.epam.carrepair.service;

/**
 * The requested resource does not exist, or the caller may not know that it exists (maps to 404).
 */
public class ResourceNotFoundException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ResourceNotFoundException(String message) {
		super(message);
	}

	/**
	 * Standard message "{resource} {id} was not found".
	 */
	public static ResourceNotFoundException of(String resource, Object id) {
		return new ResourceNotFoundException(resource + " " + id + " was not found");
	}

}
