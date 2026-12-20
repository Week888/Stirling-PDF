package stirling.software.SPDF.model.api.security;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

import lombok.Data;
import lombok.EqualsAndHashCode;

import stirling.software.common.model.api.PDFFile;

/**
 * Request parameters for lossless PDF watermark removal. Defaults target the most common electronic
 * PDF watermarks (diagonal text, semi-transparent text, and PDF watermark structures) for one-click
 * removal.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RemoveWatermarkRequest extends PDFFile {

    @Schema(
            description =
                    "Remove selectable text drawn at a diagonal angle (tilted away from 0/90/180/270 degrees)",
            defaultValue = "true")
    private Boolean removeDiagonalText = true;

    @Schema(
            description =
                    "Minimum tilt in degrees from horizontal or vertical axes to classify text as diagonal",
            defaultValue = "5.0")
    @DecimalMin(value = "1.0", message = "Minimum rotation angle must be at least 1.0 degree")
    @DecimalMax(value = "44.0", message = "Minimum rotation angle must be at most 44.0 degrees")
    private float minRotationAngle = 5.0f;

    @Schema(
            description =
                    "Remove selectable text drawn with reduced opacity via an extended graphics state",
            defaultValue = "true")
    private Boolean removeTransparentText = true;

    @Schema(
            description =
                    "Opacity threshold (0.01 - 0.99); text with opacity at or below this value is removed when removeTransparentText is enabled",
            defaultValue = "0.75")
    @DecimalMin(value = "0.01", message = "Opacity threshold must be at least 0.01")
    @DecimalMax(value = "0.99", message = "Opacity threshold must be at most 0.99")
    private float opacityThreshold = 0.75f;

    @Schema(
            description =
                    "Remove standard PDF watermark annotations, Artifact/Watermark marked content, and watermark layers",
            defaultValue = "true")
    private Boolean removeWatermarkObjects = true;

    @Schema(
            description =
                    "Optional watermark text or keywords to match and remove (separate multiple entries with newlines or commas)")
    private String watermarkText;

    @Schema(
            description = "Whether custom watermarkText matching is case-sensitive",
            defaultValue = "false")
    private Boolean caseSensitive = false;
}
