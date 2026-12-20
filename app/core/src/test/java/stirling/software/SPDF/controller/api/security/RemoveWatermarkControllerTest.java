package stirling.software.SPDF.controller.api.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import stirling.software.SPDF.model.api.security.AddWatermarkRequest;
import stirling.software.SPDF.model.api.security.RemoveWatermarkRequest;
import stirling.software.SPDF.service.pdf.WatermarkRemovalService;
import stirling.software.common.model.api.PDFFile;
import stirling.software.common.service.CustomPDFDocumentFactory;
import stirling.software.common.util.TempFile;
import stirling.software.common.util.TempFileManager;

@DisplayName("RemoveWatermarkController Tests")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RemoveWatermarkControllerTest {

    @Mock private CustomPDFDocumentFactory pdfDocumentFactory;
    @Mock private TempFileManager tempFileManager;

    private WatermarkController addController;
    private RemoveWatermarkController removeController;
    private byte[] basePdfBytes;

    @BeforeEach
    void setUp() throws Exception {
        addController = new WatermarkController(pdfDocumentFactory, tempFileManager);
        removeController =
                new RemoveWatermarkController(
                        pdfDocumentFactory, tempFileManager, new WatermarkRemovalService());

        lenient()
                .when(tempFileManager.createManagedTempFile(anyString()))
                .thenAnswer(
                        inv -> {
                            File f =
                                    Files.createTempFile("wm-test", inv.<String>getArgument(0))
                                            .toFile();
                            f.deleteOnExit();
                            TempFile tf = mock(TempFile.class);
                            lenient().when(tf.getFile()).thenReturn(f);
                            lenient().when(tf.getPath()).thenReturn(f.toPath());
                            return tf;
                        });

        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(72, 720);
                cs.showText("Original clean body text");
                cs.endText();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            basePdfBytes = baos.toByteArray();
        }
    }

    private static byte[] readResponse(ResponseEntity<Resource> response) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (InputStream in = response.getBody().getInputStream()) {
            in.transferTo(baos);
        }
        return baos.toByteArray();
    }

    @Test
    @DisplayName("Round-trip: strips diagonal watermark added by WatermarkController in one click")
    void roundTripAddAndRemoveWatermark() throws Exception {
        MockMultipartFile input =
                new MockMultipartFile(
                        "fileInput", "sample.pdf", MediaType.APPLICATION_PDF_VALUE, basePdfBytes);

        when(pdfDocumentFactory.load(any(MultipartFile.class)))
                .thenAnswer(inv -> Loader.loadPDF(inv.<MultipartFile>getArgument(0).getBytes()));
        when(pdfDocumentFactory.load(any(PDFFile.class)))
                .thenAnswer(
                        inv ->
                                Loader.loadPDF(
                                        inv.<PDFFile>getArgument(0).getFileInput().getBytes()));

        AddWatermarkRequest addReq = new AddWatermarkRequest();
        addReq.setFileInput(input);
        addReq.setWatermarkType("text");
        addReq.setWatermarkText("CONFIDENTIAL SAMPLE");
        addReq.setRotation(45f);
        addReq.setOpacity(0.5f);

        ResponseEntity<Resource> watermarkedResp = addController.addWatermark(addReq);
        assertEquals(HttpStatus.OK, watermarkedResp.getStatusCode());
        byte[] watermarkedBytes = readResponse(watermarkedResp);

        try (PDDocument doc = Loader.loadPDF(watermarkedBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(false);
            String wmText = stripper.getText(doc);
            assertTrue(
                    wmText.replaceAll("\\s+", "").contains("CONFIDENTIALSAMPLE"),
                    "Expected watermark text before removal; got: " + wmText);
            assertTrue(wmText.contains("Original clean body text"));
        }

        MockMultipartFile watermarkedFile =
                new MockMultipartFile(
                        "fileInput",
                        "sample.pdf",
                        MediaType.APPLICATION_PDF_VALUE,
                        watermarkedBytes);
        RemoveWatermarkRequest removeReq = new RemoveWatermarkRequest();
        removeReq.setFileInput(watermarkedFile);

        ResponseEntity<Resource> cleanedResp = removeController.removeWatermark(removeReq);
        assertEquals(HttpStatus.OK, cleanedResp.getStatusCode());
        byte[] cleanedBytes = readResponse(cleanedResp);

        try (PDDocument doc = Loader.loadPDF(cleanedBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(false);
            String cleanedText = stripper.getText(doc);
            assertTrue(cleanedText.contains("Original clean body text"));
            assertFalse(
                    cleanedText.replaceAll("\\s+", "").contains("CONFIDENTIAL"),
                    "Watermark text must be completely removed; got: " + cleanedText);
        }
    }

    @Test
    @DisplayName(
            "Auto-selects Chinese font when adding Chinese watermark with default roman alphabet")
    void autoDetectsChineseFontForAddWatermark() throws Exception {
        MockMultipartFile input =
                new MockMultipartFile(
                        "fileInput", "sample.pdf", MediaType.APPLICATION_PDF_VALUE, basePdfBytes);
        when(pdfDocumentFactory.load(any(MultipartFile.class)))
                .thenAnswer(inv -> Loader.loadPDF(inv.<MultipartFile>getArgument(0).getBytes()));

        AddWatermarkRequest addReq = new AddWatermarkRequest();
        addReq.setFileInput(input);
        addReq.setWatermarkType("text");
        addReq.setWatermarkText("测试中文水印 2026");
        addReq.setRotation(30f);

        ResponseEntity<Resource> resp = addController.addWatermark(addReq);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        byte[] bytes = readResponse(resp);
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            String text = new PDFTextStripper().getText(doc).replaceAll("\\s+", "");
            assertTrue(text.contains("测试中文水印2026"), "Expected Chinese watermark text in PDF");
        }
    }

    @Test
    @DisplayName("Rejects path traversal filenames")
    void rejectsPathTraversalFilename() {
        MockMultipartFile badFile =
                new MockMultipartFile(
                        "fileInput", "../evil.pdf", MediaType.APPLICATION_PDF_VALUE, basePdfBytes);
        RemoveWatermarkRequest req = new RemoveWatermarkRequest();
        req.setFileInput(badFile);

        assertThrows(SecurityException.class, () -> removeController.removeWatermark(req));
    }
}
