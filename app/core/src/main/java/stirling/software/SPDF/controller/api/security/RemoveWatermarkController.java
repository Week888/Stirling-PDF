package stirling.software.SPDF.controller.api.security;

import java.io.IOException;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.multipart.MultipartFile;

import io.swagger.v3.oas.annotations.Operation;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import stirling.software.SPDF.config.swagger.StandardPdfResponse;
import stirling.software.SPDF.model.api.security.RemoveWatermarkRequest;
import stirling.software.SPDF.service.pdf.WatermarkRemovalService;
import stirling.software.common.annotations.AutoJobPostMapping;
import stirling.software.common.annotations.api.SecurityApi;
import stirling.software.common.enumeration.ResourceWeight;
import stirling.software.common.model.tool.ToolFormat;
import stirling.software.common.model.tool.ToolIO;
import stirling.software.common.service.CustomPDFDocumentFactory;
import stirling.software.common.util.ExceptionUtils;
import stirling.software.common.util.GeneralUtils;
import stirling.software.common.util.TempFile;
import stirling.software.common.util.TempFileManager;
import stirling.software.common.util.WebResponseUtils;

@SecurityApi
@Slf4j
@RequiredArgsConstructor
public class RemoveWatermarkController {

    private final CustomPDFDocumentFactory pdfDocumentFactory;
    private final TempFileManager tempFileManager;
    private final WatermarkRemovalService watermarkRemovalService;

    @AutoJobPostMapping(
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            value = "/remove-watermark",
            resourceWeight = ResourceWeight.MEDIUM_WEIGHT)
    @StandardPdfResponse
    @ToolIO(produces = ToolFormat.PDF)
    @Operation(
            summary = "Remove watermarks from a PDF file",
            description =
                    "Losslessly removes diagonal text watermarks, semi-transparent text watermarks,"
                            + " standard PDF watermark objects, or custom watermark text while"
                            + " preserving body text, images, tables, and layout.")
    public ResponseEntity<Resource> removeWatermark(
            @Valid @ModelAttribute RemoveWatermarkRequest request) throws IOException {
        MultipartFile inputFile = request.getFileInput();
        String originalFilename = inputFile.getOriginalFilename();
        if (originalFilename != null
                && (originalFilename.contains("..") || originalFilename.startsWith("/"))) {
            throw new SecurityException("Invalid file path in fileInput");
        }

        WatermarkRemovalService.Options options =
                WatermarkRemovalService.Options.of(
                        !Boolean.FALSE.equals(request.getRemoveDiagonalText()),
                        request.getMinRotationAngle(),
                        !Boolean.FALSE.equals(request.getRemoveTransparentText()),
                        request.getOpacityThreshold(),
                        !Boolean.FALSE.equals(request.getRemoveWatermarkObjects()),
                        request.getWatermarkText(),
                        Boolean.TRUE.equals(request.getCaseSensitive()));

        try (PDDocument document = pdfDocumentFactory.load(request)) {
            int removed = watermarkRemovalService.removeWatermarks(document, options);
            log.info(
                    "Removed {} watermark elements from '{}' ({} pages)",
                    removed,
                    originalFilename,
                    document.getNumberOfPages());

            TempFile tempOut = tempFileManager.createManagedTempFile(".pdf");
            try {
                document.save(tempOut.getFile());
            } catch (IOException e) {
                tempOut.close();
                throw e;
            }

            return WebResponseUtils.pdfFileToWebResponse(
                    tempOut, GeneralUtils.generateFilename(originalFilename, ".pdf"));
        } catch (IOException e) {
            throw ExceptionUtils.handlePdfException(e, "during watermark removal");
        }
    }
}
