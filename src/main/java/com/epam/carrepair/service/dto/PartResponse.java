package com.epam.carrepair.service.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A part as returned to a caller. There is one record per audience and each declares exactly the fields that audience
 * may see, so a variant cannot leak a field by someone forgetting to null it: {@link AdminPartResponse} carries the
 * purchase price, {@link MechanicPartResponse} has no such component and the field is absent from its JSON. The
 * hierarchy is sealed, so a new variant must be added here deliberately.
 */
@Schema(description = "A part. ADMIN receives AdminPartResponse; MECHANIC receives MechanicPartResponse, which has no "
		+ "purchasePrice.", oneOf = {AdminPartResponse.class, MechanicPartResponse.class})
public sealed interface PartResponse permits AdminPartResponse, MechanicPartResponse {

	Long id();

	String sku();

	String name();

	BigDecimal salePrice();

	boolean active();

}
