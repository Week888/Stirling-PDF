package stirling.software.SPDF.service.pdf;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentGroup;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationUnknown;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

@DisplayName("WatermarkRemovalService Tests")
class WatermarkRemovalServiceTest {

    private final WatermarkRemovalService service = new WatermarkRemovalService();

    private static WatermarkRemovalService.Options defaultOptions() {
        return WatermarkRemovalService.Options.of(true, 5.0f, true, 0.75f, true, null, false);
    }

    private static String extractText(PDDocument document) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        document.save(baos);
        try (PDDocument reloaded = Loader.loadPDF(baos.toByteArray())) {
            return new PDFTextStripper().getText(reloaded);
        }
    }

    @Test
    @DisplayName(
            "Removes diagonal CJK watermark via Tm while preserving body, 90-deg text, and images")
    void removesDiagonalCjkTextAndPreservesBodyAndImages() throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);

            PDFont cjkFont;
            try (InputStream is =
                    new ClassPathResource("static/fonts/NotoSansSC-Regular.ttf").getInputStream()) {
                cjkFont = PDType0Font.load(doc, is);
            }

            BufferedImage qrPlaceholder = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
            PDImageXObject image = LosslessFactory.createFromImage(doc, qrPlaceholder);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                // Horizontal body text
                cs.beginText();
                cs.setFont(cjkFont, 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("账户历史明细 2026-01-14 金额 +50,000.00");
                cs.endText();

                // Orthogonal 90-degree text (must be preserved)
                cs.beginText();
                cs.setFont(cjkFont, 10);
                cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(90), 30, 400));
                cs.showText("竖排表头");
                cs.endText();

                // Embedded image (must be preserved)
                cs.drawImage(image, 450, 720, 40, 40);

                // Repeated 30-degree diagonal text watermark
                cs.setNonStrokingColor(Color.LIGHT_GRAY);
                for (int y = 200; y <= 600; y += 200) {
                    cs.beginText();
                    cs.setFont(cjkFont, 18);
                    cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(30), 80, y));
                    cs.showText("样本水印 64992144 2026-12-07");
                    cs.endText();
                }
            }

            int removed = service.removeWatermarks(doc, defaultOptions());
            assertTrue(removed >= 3, "Expected all diagonal watermark draws to be removed");

            String text = extractText(doc);
            String compact = text.replaceAll("\\s+", "");
            assertTrue(text.contains("账户历史明细"), "Horizontal Chinese body text must remain");
            assertTrue(text.contains("+50,000.00"), "Numeric table values must remain");
            assertTrue(
                    compact.contains("竖")
                            && compact.contains("排")
                            && compact.contains("表")
                            && compact.contains("头"),
                    "Orthogonal 90-degree text must remain; got: " + text);
            assertFalse(compact.contains("样本水印"), "Diagonal watermark text must be removed");
            assertFalse(compact.contains("64992144"), "Diagonal watermark code must be removed");

            boolean hasImage = false;
            for (COSName name : page.getResources().getXObjectNames()) {
                if (page.getResources().getXObject(name) instanceof PDImageXObject) {
                    hasImage = true;
                }
            }
            assertTrue(hasImage, "Embedded image must be preserved");
        }
    }

    @Test
    @DisplayName("Removes diagonal text drawn via CTM rotation and rotated Form XObject")
    void removesDiagonalTextViaCtmAndFormXObject() throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            // Form XObject holding horizontal watermark text, invoked rotated by page CTM
            PDFormXObject watermarkForm = new PDFormXObject(doc);
            watermarkForm.setBBox(new PDRectangle(200, 40));
            PDResources formRes = new PDResources();
            COSName formFontName = formRes.add(font);
            watermarkForm.setResources(formRes);
            try (OutputStream out = watermarkForm.getCOSObject().createOutputStream()) {
                String stream =
                        "BT /" + formFontName.getName() + " 20 Tf 0 10 Td (FORM WATERMARK) Tj ET\n";
                out.write(stream.getBytes());
            }

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("Keep Normal Body");
                cs.endText();

                // Diagonal CTM direct text
                cs.saveGraphicsState();
                cs.transform(Matrix.getRotateInstance(Math.toRadians(45), 150, 400));
                cs.beginText();
                cs.setFont(font, 24);
                cs.showText("CTM DIAGONAL");
                cs.endText();
                cs.restoreGraphicsState();

                // Diagonal CTM Form XObject invocation
                cs.saveGraphicsState();
                cs.transform(Matrix.getRotateInstance(Math.toRadians(-35), 100, 500));
                cs.drawForm(watermarkForm);
                cs.restoreGraphicsState();
            }

            int removed = service.removeWatermarks(doc, defaultOptions());
            assertTrue(removed >= 2);

            String text = extractText(doc);
            assertTrue(text.contains("Keep Normal Body"));
            assertFalse(text.contains("CTM DIAGONAL"));
            assertFalse(text.contains("FORM WATERMARK"));
        }
    }

    @Test
    @DisplayName("Strips only diagonal watermark inside a mixed-content Form XObject")
    void filtersMixedContentFormXObjectLosslessly() throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            PDFormXObject pageForm = new PDFormXObject(doc);
            pageForm.setBBox(PDRectangle.A4);
            PDResources formRes = new PDResources();
            COSName f = formRes.add(font);
            pageForm.setResources(formRes);
            try (OutputStream out = pageForm.getCOSObject().createOutputStream()) {
                String stream =
                        "BT /"
                                + f.getName()
                                + " 12 Tf 1 0 0 1 50 700 Tm (Normal Form Body) Tj ET\n"
                                + "BT /"
                                + f.getName()
                                + " 24 Tf 0.707 0.707 -0.707 0.707 100 400 Tm (Diagonal Inside Form) Tj ET\n";
                out.write(stream.getBytes());
            }

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.drawForm(pageForm);
            }

            int removed = service.removeWatermarks(doc, defaultOptions());
            assertEquals(1, removed);

            String text = extractText(doc);
            assertTrue(text.contains("Normal Form Body"));
            assertFalse(text.contains("Diagonal Inside Form"));
        }
    }

    @Test
    @DisplayName(
            "Removes semi-transparent horizontal text when enabled and preserves when disabled")
    void removesSemiTransparentHorizontalTextConditionally() throws Exception {
        byte[] pdfBytes;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("Opaque Body Text");
                cs.endText();

                PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
                gs.setNonStrokingAlphaConstant(0.4f);
                cs.saveGraphicsState();
                cs.setGraphicsStateParameters(gs);
                cs.beginText();
                cs.setFont(font, 36);
                cs.newLineAtOffset(100, 400);
                cs.showText("CONFIDENTIAL");
                cs.endText();
                cs.restoreGraphicsState();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            pdfBytes = baos.toByteArray();
        }

        // Enabled: removes transparent watermark
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            int removed = service.removeWatermarks(doc, defaultOptions());
            assertEquals(1, removed);
            String text = extractText(doc);
            assertTrue(text.contains("Opaque Body Text"));
            assertFalse(text.contains("CONFIDENTIAL"));
        }

        // Disabled: keeps horizontal transparent text
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            WatermarkRemovalService.Options diagOnly =
                    WatermarkRemovalService.Options.of(true, 5.0f, false, 0.75f, true, null, false);
            int removed = service.removeWatermarks(doc, diagOnly);
            assertEquals(0, removed);
            String text = extractText(doc);
            assertTrue(text.contains("CONFIDENTIAL"));
        }
    }

    @Test
    @DisplayName(
            "Removes standard Watermark annotations, Artifact/Watermark blocks, and watermark OCG layers")
    void removesStandardWatermarkObjects() throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            // Standard /Watermark annotation + normal /Text annotation
            COSDictionary wmAnnotDict = new COSDictionary();
            wmAnnotDict.setName(COSName.TYPE, "Annot");
            wmAnnotDict.setName(COSName.SUBTYPE, "Watermark");
            PDAnnotation wmAnnot = new PDAnnotationUnknown(wmAnnotDict);
            PDAnnotationText normalAnnot = new PDAnnotationText();
            normalAnnot.setContents("Keep comment");
            page.setAnnotations(List.of(wmAnnot, normalAnnot));

            PDOptionalContentGroup ocg = new PDOptionalContentGroup("Watermark Layer");
            COSDictionary artifactProps = new COSDictionary();
            artifactProps.setName(COSName.SUBTYPE, "Watermark");

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("Regular Document Text");
                cs.endText();

                cs.beginMarkedContent(COSName.ARTIFACT, PDPropertyList.create(artifactProps));
                cs.beginText();
                cs.setFont(font, 20);
                cs.newLineAtOffset(100, 500);
                cs.showText("ARTIFACT WATERMARK");
                cs.endText();
                cs.endMarkedContent();

                cs.beginMarkedContent(COSName.OC, ocg);
                cs.beginText();
                cs.setFont(font, 20);
                cs.newLineAtOffset(100, 400);
                cs.showText("OCG WATERMARK");
                cs.endText();
                cs.endMarkedContent();
            }

            int removed = service.removeWatermarks(doc, defaultOptions());
            assertTrue(removed >= 3);
            assertEquals(1, page.getAnnotations().size(), "Normal annotation must be preserved");

            String text = extractText(doc);
            assertTrue(text.contains("Regular Document Text"));
            assertFalse(text.contains("ARTIFACT WATERMARK"));
            assertFalse(text.contains("OCG WATERMARK"));
        }
    }

    @Test
    @DisplayName("Removes opaque horizontal text matching custom watermarkText terms")
    void removesCustomWatermarkTextTerms() throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(font, 12);
                cs.newLineAtOffset(50, 750);
                cs.showText("Invoice Total: $100");
                cs.endText();

                cs.beginText();
                cs.setFont(font, 14);
                cs.newLineAtOffset(50, 500);
                cs.showText("Internal Draft Copy");
                cs.endText();
            }

            WatermarkRemovalService.Options customOnly =
                    WatermarkRemovalService.Options.of(
                            false, 5.0f, false, 0.75f, false, "draft copy", false);
            int removed = service.removeWatermarks(doc, customOnly);
            assertEquals(1, removed);

            String text = extractText(doc);
            assertTrue(text.contains("Invoice Total: $100"));
            assertFalse(text.contains("Internal Draft Copy"));
        }
    }
}
