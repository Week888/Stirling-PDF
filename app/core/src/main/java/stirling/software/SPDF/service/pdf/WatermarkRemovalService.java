package stirling.software.SPDF.service.pdf;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdfwriter.ContentStreamWriter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentGroup;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.util.Matrix;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Losslessly strips electronic/vector PDF watermarks by filtering PDF content streams, nested Form
 * XObjects, marked content blocks, and watermark annotations while leaving body text, vector
 * tables, images, and layout untouched.
 */
@Service
@Slf4j
public class WatermarkRemovalService {

    private static final int MAX_FORM_DEPTH = 12;
    private static final COSName ARTIFACT = COSName.getPDFName("Artifact");
    private static final COSName WATERMARK = COSName.getPDFName("Watermark");
    private static final COSName SUBTYPE = COSName.SUBTYPE;
    private static final COSName OC = COSName.OC;

    public record Options(
            boolean removeDiagonalText,
            float minRotationAngle,
            boolean removeTransparentText,
            float opacityThreshold,
            boolean removeWatermarkObjects,
            List<String> watermarkTerms,
            boolean caseSensitive) {

        public static Options of(
                boolean removeDiagonalText,
                float minRotationAngle,
                boolean removeTransparentText,
                float opacityThreshold,
                boolean removeWatermarkObjects,
                String watermarkText,
                boolean caseSensitive) {
            return new Options(
                    removeDiagonalText,
                    minRotationAngle,
                    removeTransparentText,
                    opacityThreshold,
                    removeWatermarkObjects,
                    parseTerms(watermarkText, caseSensitive),
                    caseSensitive);
        }

        private static List<String> parseTerms(String raw, boolean caseSensitive) {
            if (raw == null || raw.isBlank()) {
                return List.of();
            }
            List<String> terms = new ArrayList<>();
            for (String part : raw.split("[,\\r\\n]+")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    terms.add(caseSensitive ? trimmed : trimmed.toLowerCase(Locale.ROOT));
                }
            }
            return List.copyOf(terms);
        }
    }

    /**
     * Removes matching watermark elements from all pages in {@code document} in place.
     *
     * @return total number of removed watermark operators, annotations, and form invocations
     */
    public int removeWatermarks(PDDocument document, Options options) throws IOException {
        int totalRemoved = 0;
        Set<COSStream> processedForms = Collections.newSetFromMap(new IdentityHashMap<>());

        for (PDPage page : document.getPages()) {
            if (options.removeWatermarkObjects()) {
                totalRemoved += removeWatermarkAnnotations(page);
            }
            totalRemoved += filterPageContent(document, page, options, processedForms);
        }

        log.debug(
                "Removed {} watermark elements across {} pages",
                totalRemoved,
                document.getNumberOfPages());
        return totalRemoved;
    }

    private int removeWatermarkAnnotations(PDPage page) throws IOException {
        List<PDAnnotation> annotations = page.getAnnotations();
        if (annotations == null || annotations.isEmpty()) {
            return 0;
        }
        int removed = 0;
        List<PDAnnotation> kept = new ArrayList<>(annotations.size());
        for (PDAnnotation annotation : annotations) {
            if (isWatermarkAnnotation(annotation)) {
                removed++;
            } else {
                kept.add(annotation);
            }
        }
        if (removed > 0) {
            page.setAnnotations(kept);
        }
        return removed;
    }

    private boolean isWatermarkAnnotation(PDAnnotation annotation) {
        String subtype = annotation.getSubtype();
        if ("Watermark".equalsIgnoreCase(subtype)) {
            return true;
        }
        COSDictionary dict = annotation.getCOSObject();
        String name = dict.getString(COSName.NM);
        String subject = dict.getString(COSName.SUBJ);
        return containsWatermarkLabel(name) || containsWatermarkLabel(subject);
    }

    private int filterPageContent(
            PDDocument document, PDPage page, Options options, Set<COSStream> processedForms)
            throws IOException {
        List<Object> tokens = new PDFStreamParser(page).parse();
        if (tokens.isEmpty()) {
            return 0;
        }
        Set<COSStream> recursionStack = Collections.newSetFromMap(new IdentityHashMap<>());
        FilterResult result =
                filterTokens(
                        tokens,
                        page.getResources(),
                        new Matrix(),
                        options,
                        processedForms,
                        recursionStack,
                        0);
        if (result.streamModified()) {
            PDStream newStream = new PDStream(document);
            try (OutputStream out = newStream.createOutputStream(COSName.FLATE_DECODE)) {
                new ContentStreamWriter(out).writeTokens(result.outputTokens());
            }
            page.setContents(newStream);
        }
        return result.removedCount();
    }

    private int filterFormXObject(
            PDFormXObject form,
            PDResources fallbackResources,
            Options options,
            Set<COSStream> processedForms,
            Set<COSStream> recursionStack,
            int depth)
            throws IOException {
        if (depth >= MAX_FORM_DEPTH) {
            return 0;
        }
        COSStream cosStream = form.getCOSObject();
        if (!processedForms.add(cosStream) || !recursionStack.add(cosStream)) {
            return 0;
        }
        try {
            List<Object> tokens = new PDFStreamParser(form).parse();
            if (tokens.isEmpty()) {
                return 0;
            }
            PDResources formResources =
                    form.getResources() != null ? form.getResources() : fallbackResources;
            Matrix formMatrix = form.getMatrix() != null ? form.getMatrix() : new Matrix();
            FilterResult result =
                    filterTokens(
                            tokens,
                            formResources,
                            formMatrix,
                            options,
                            processedForms,
                            recursionStack,
                            depth + 1);
            if (result.streamModified()) {
                try (OutputStream out = cosStream.createOutputStream(COSName.FLATE_DECODE)) {
                    new ContentStreamWriter(out).writeTokens(result.outputTokens());
                }
            }
            return result.removedCount();
        } finally {
            recursionStack.remove(cosStream);
        }
    }

    private FilterResult filterTokens(
            List<Object> tokens,
            PDResources resources,
            Matrix initialCtm,
            Options options,
            Set<COSStream> processedForms,
            Set<COSStream> recursionStack,
            int depth)
            throws IOException {
        List<Object> output = new ArrayList<>(tokens.size());
        List<Object> operands = new ArrayList<>();
        Deque<GraphicsState> stateStack = new ArrayDeque<>();
        stateStack.push(new GraphicsState(initialCtm.clone()));

        int removedCount = 0;
        boolean streamModified = false;

        // Tracks nested BMC/BDC blocks when skipping a watermark marked-content region.
        int skipMarkedDepth = 0;

        boolean inTextBlock = false;
        Matrix textMatrix = new Matrix();
        List<TextCommand> textBlockCommands = new ArrayList<>();

        for (Object token : tokens) {
            if (!(token instanceof Operator operator)) {
                operands.add(token);
                continue;
            }

            String opName = operator.getName();

            if (skipMarkedDepth > 0) {
                switch (opName) {
                    case "BMC", "BDC" -> skipMarkedDepth++;
                    case "EMC" -> skipMarkedDepth--;
                    // Preserve graphics state stack balance even inside a dropped marked block.
                    case "q" -> {
                        stateStack.push(stateStack.peek().copy());
                        output.add(operator);
                    }
                    case "Q" -> {
                        if (stateStack.size() > 1) {
                            stateStack.pop();
                        }
                        output.add(operator);
                    }
                    default -> {}
                }
                operands.clear();
                continue;
            }

            if (options.removeWatermarkObjects()
                    && ("BMC".equals(opName) || "BDC".equals(opName))
                    && isWatermarkMarkedContent(operands, resources)) {
                skipMarkedDepth = 1;
                removedCount++;
                streamModified = true;
                operands.clear();
                continue;
            }

            GraphicsState currentState = stateStack.peek();

            if ("BT".equals(opName)) {
                inTextBlock = true;
                textMatrix = new Matrix();
                textBlockCommands.clear();
                textBlockCommands.add(
                        new TextCommand(List.of(), operator, false, false, false, null));
                operands.clear();
                continue;
            }

            if (inTextBlock) {
                if ("ET".equals(opName)) {
                    textBlockCommands.add(
                            new TextCommand(List.of(), operator, false, false, false, null));
                    int blockRemoved = flushTextBlock(textBlockCommands, options, output);
                    if (blockRemoved > 0) {
                        removedCount += blockRemoved;
                        streamModified = true;
                    }
                    textBlockCommands.clear();
                    inTextBlock = false;
                    operands.clear();
                    continue;
                }

                updateStateForOperator(opName, operands, currentState, stateStack, resources);

                if ("Tm".equals(opName)) {
                    Matrix parsed = matrixOf(operands);
                    if (parsed != null) {
                        textMatrix = parsed;
                    }
                }

                boolean isTextShow = isTextShowOperator(opName);
                boolean diagonalMatch = false;
                boolean transparentMatch = false;
                String decodedText = null;

                if (isTextShow && hasNonEmptyText(operands)) {
                    Matrix effective = textMatrix.multiply(currentState.ctm);
                    if (options.removeDiagonalText()
                            && isDiagonalMatrix(effective, options.minRotationAngle())) {
                        diagonalMatch = true;
                    }
                    if (options.removeTransparentText()
                            && isTransparentText(currentState, options.opacityThreshold())) {
                        transparentMatch = true;
                    }
                    if (!options.watermarkTerms().isEmpty()) {
                        decodedText = decodeTextOperands(opName, operands, currentState.font);
                    }
                }

                textBlockCommands.add(
                        new TextCommand(
                                new ArrayList<>(operands),
                                operator,
                                isTextShow,
                                diagonalMatch,
                                transparentMatch,
                                decodedText));
                operands.clear();
                continue;
            }

            updateStateForOperator(opName, operands, currentState, stateStack, resources);

            if ("Do".equals(opName)
                    && resources != null
                    && operands.size() == 1
                    && operands.get(0) instanceof COSName xObjectName) {
                PDXObject xObject = getXObjectSafe(resources, xObjectName);
                if (xObject instanceof PDFormXObject form) {
                    if (shouldDropFormInvocation(form, resources, currentState, options)) {
                        removedCount++;
                        streamModified = true;
                        operands.clear();
                        continue;
                    }
                    removedCount +=
                            filterFormXObject(
                                    form,
                                    resources,
                                    options,
                                    processedForms,
                                    recursionStack,
                                    depth);
                }
            }

            output.addAll(operands);
            output.add(operator);
            operands.clear();
        }

        // Flush an unterminated BT block defensively so malformed streams never lose body text.
        if (inTextBlock && !textBlockCommands.isEmpty()) {
            int blockRemoved = flushTextBlock(textBlockCommands, options, output);
            if (blockRemoved > 0) {
                removedCount += blockRemoved;
                streamModified = true;
            }
        }

        return new FilterResult(output, removedCount, streamModified);
    }

    private int flushTextBlock(List<TextCommand> commands, Options options, List<Object> output) {
        boolean wholeBlockTextMatches = false;
        if (!options.watermarkTerms().isEmpty()) {
            StringBuilder combined = new StringBuilder();
            for (TextCommand cmd : commands) {
                if (cmd.decodedText() != null) {
                    combined.append(cmd.decodedText());
                }
            }
            wholeBlockTextMatches = matchesAnyTerm(combined.toString(), options);
        }

        int totalTextOps = 0;
        int matchedTextOps = 0;
        boolean[] dropFlags = new boolean[commands.size()];

        for (int i = 0; i < commands.size(); i++) {
            TextCommand cmd = commands.get(i);
            if (!cmd.isTextShow()) {
                continue;
            }
            totalTextOps++;
            boolean termMatch =
                    wholeBlockTextMatches
                            || (cmd.decodedText() != null
                                    && matchesAnyTerm(cmd.decodedText(), options));
            if (cmd.diagonalMatch() || cmd.transparentMatch() || termMatch) {
                dropFlags[i] = true;
                matchedTextOps++;
            }
        }

        if (matchedTextOps == 0) {
            for (TextCommand cmd : commands) {
                output.addAll(cmd.operands());
                output.add(cmd.operator());
            }
            return 0;
        }

        // Drop the entire BT..ET block only when every text operator is a watermark and no
        // persistent graphics/text-state operators inside the block could affect later blocks.
        if (totalTextOps > 0
                && matchedTextOps == totalTextOps
                && !hasPersistentStateOperators(commands)) {
            return matchedTextOps;
        }

        for (int i = 0; i < commands.size(); i++) {
            TextCommand cmd = commands.get(i);
            if (!dropFlags[i]) {
                output.addAll(cmd.operands());
                output.add(cmd.operator());
                continue;
            }
            // Preserve side effects of ' and " positioning/spacing operators for remaining text.
            String opName = cmd.operator().getName();
            if ("'".equals(opName)) {
                output.add(Operator.getOperator("T*"));
            } else if ("\"".equals(opName) && cmd.operands().size() >= 3) {
                output.add(cmd.operands().get(0));
                output.add(Operator.getOperator("Tw"));
                output.add(cmd.operands().get(1));
                output.add(Operator.getOperator("Tc"));
                output.add(Operator.getOperator("T*"));
            }
        }
        return matchedTextOps;
    }

    private static boolean hasPersistentStateOperators(List<TextCommand> commands) {
        for (TextCommand cmd : commands) {
            String op = cmd.operator().getName();
            if ("BT".equals(op)
                    || "ET".equals(op)
                    || "Tm".equals(op)
                    || "Td".equals(op)
                    || "TD".equals(op)
                    || "T*".equals(op)
                    || isTextShowOperator(op)) {
                continue;
            }
            return true;
        }
        return false;
    }

    private boolean shouldDropFormInvocation(
            PDFormXObject form,
            PDResources parentResources,
            GraphicsState currentState,
            Options options) {
        if (!options.removeDiagonalText() && !options.removeTransparentText()) {
            return false;
        }
        Matrix formMatrix = form.getMatrix() != null ? form.getMatrix() : new Matrix();
        Matrix effectiveCtm = formMatrix.multiply(currentState.ctm);
        boolean diagonalCtm =
                options.removeDiagonalText()
                        && isDiagonalMatrix(effectiveCtm, options.minRotationAngle());
        boolean transparentCtm =
                options.removeTransparentText()
                        && isTransparentText(currentState, options.opacityThreshold());
        if (!diagonalCtm && !transparentCtm) {
            return false;
        }
        return isPureTextForm(form, parentResources);
    }

    /**
     * Checks whether a Form XObject draws text without embedding raster images or nested forms, so
     * dropping a rotated/transparent {@code Do} call cannot discard stamps, logos, or page figures.
     */
    private boolean isPureTextForm(PDFormXObject form, PDResources fallbackResources) {
        try {
            List<Object> tokens = new PDFStreamParser(form).parse();
            PDResources formResources =
                    form.getResources() != null ? form.getResources() : fallbackResources;
            boolean hasText = false;
            List<Object> operands = new ArrayList<>();
            for (Object token : tokens) {
                if (!(token instanceof Operator op)) {
                    operands.add(token);
                    continue;
                }
                String name = op.getName();
                if (isTextShowOperator(name) && hasNonEmptyText(operands)) {
                    hasText = true;
                } else if ("BI".equals(name)) {
                    return false;
                } else if ("Do".equals(name)
                        && formResources != null
                        && operands.size() == 1
                        && operands.get(0) instanceof COSName xObjName) {
                    PDXObject nested = getXObjectSafe(formResources, xObjName);
                    if (nested instanceof PDImageXObject) {
                        return false;
                    }
                }
                operands.clear();
            }
            return hasText;
        } catch (IOException e) {
            log.debug("Failed to inspect Form XObject: {}", e.getMessage());
            return false;
        }
    }

    private void updateStateForOperator(
            String opName,
            List<Object> operands,
            GraphicsState currentState,
            Deque<GraphicsState> stateStack,
            PDResources resources) {
        switch (opName) {
            case "q" -> stateStack.push(currentState.copy());
            case "Q" -> {
                if (stateStack.size() > 1) {
                    stateStack.pop();
                }
            }
            case "cm" -> {
                Matrix m = matrixOf(operands);
                if (m != null) {
                    currentState.ctm = m.multiply(currentState.ctm);
                }
            }
            case "gs" -> {
                if (resources != null
                        && operands.size() == 1
                        && operands.get(0) instanceof COSName gsName) {
                    PDExtendedGraphicsState gs = resources.getExtGState(gsName);
                    if (gs != null) {
                        if (gs.getNonStrokingAlphaConstant() != null) {
                            currentState.nonStrokingAlpha = gs.getNonStrokingAlphaConstant();
                        }
                        if (gs.getStrokingAlphaConstant() != null) {
                            currentState.strokingAlpha = gs.getStrokingAlphaConstant();
                        }
                    }
                }
            }
            case "Tf" -> {
                if (resources != null
                        && operands.size() >= 2
                        && operands.get(0) instanceof COSName fontName) {
                    try {
                        currentState.font = resources.getFont(fontName);
                    } catch (IOException e) {
                        log.debug(
                                "Unable to resolve font {}: {}",
                                fontName.getName(),
                                e.getMessage());
                        currentState.font = null;
                    }
                }
            }
            case "Tr" -> {
                if (operands.size() == 1 && operands.get(0) instanceof COSNumber mode) {
                    currentState.textRenderingMode = mode.intValue();
                }
            }
            default -> {}
        }
    }

    private boolean isWatermarkMarkedContent(List<Object> operands, PDResources resources) {
        if (operands.isEmpty() || !(operands.get(0) instanceof COSName tag)) {
            return false;
        }
        if (WATERMARK.equals(tag) || containsWatermarkLabel(tag.getName())) {
            return true;
        }
        if (operands.size() < 2) {
            return false;
        }
        if (!(operands.get(1) instanceof COSBase properties)) {
            return false;
        }
        if (ARTIFACT.equals(tag)) {
            COSDictionary propDict = resolvePropertyDict(properties, resources);
            if (propDict != null) {
                COSName subtype = propDict.getCOSName(SUBTYPE);
                if (WATERMARK.equals(subtype)
                        || (subtype != null && containsWatermarkLabel(subtype.getName()))) {
                    return true;
                }
            }
        }
        if (OC.equals(tag) && properties instanceof COSName propName && resources != null) {
            PDPropertyList propertyList = resources.getProperties(propName);
            if (propertyList instanceof PDOptionalContentGroup ocg
                    && containsWatermarkLabel(ocg.getName())) {
                return true;
            }
        }
        return false;
    }

    private COSDictionary resolvePropertyDict(COSBase properties, PDResources resources) {
        if (properties instanceof COSDictionary dict) {
            return dict;
        }
        if (properties instanceof COSName propName && resources != null) {
            PDPropertyList list = resources.getProperties(propName);
            if (list != null) {
                return list.getCOSObject();
            }
        }
        return null;
    }

    static boolean isDiagonalMatrix(Matrix matrix, float minRotationAngle) {
        float a = matrix.getScaleX();
        float b = matrix.getShearY();
        if (Math.abs(a) < 1e-6f && Math.abs(b) < 1e-6f) {
            return false;
        }
        double angle = Math.toDegrees(Math.atan2(b, a));
        double normalized = ((angle % 360.0) + 360.0) % 360.0;
        double mod90 = normalized % 90.0;
        double distFromAxis = Math.min(mod90, 90.0 - mod90);
        return distFromAxis >= minRotationAngle;
    }

    private boolean isTransparentText(GraphicsState state, float opacityThreshold) {
        float effectiveAlpha =
                switch (state.textRenderingMode) {
                    case 1 -> state.strokingAlpha;
                    case 2 -> Math.min(state.nonStrokingAlpha, state.strokingAlpha);
                    default -> state.nonStrokingAlpha;
                };
        return effectiveAlpha < 0.999f && effectiveAlpha <= opacityThreshold + 1e-4f;
    }

    private boolean matchesAnyTerm(String text, Options options) {
        if (text == null || text.isBlank() || options.watermarkTerms().isEmpty()) {
            return false;
        }
        String candidate = options.caseSensitive() ? text : text.toLowerCase(Locale.ROOT);
        for (String term : options.watermarkTerms()) {
            if (candidate.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private String decodeTextOperands(String opName, List<Object> operands, PDFont font) {
        if (operands.isEmpty()) {
            return "";
        }
        Object target =
                "\"".equals(opName) && operands.size() >= 3
                        ? operands.get(2)
                        : operands.get(operands.size() - 1);
        if (target instanceof COSString cosString) {
            return decodeCosString(cosString, font);
        }
        if (target instanceof COSArray array) {
            StringBuilder sb = new StringBuilder();
            for (COSBase item : array) {
                if (item instanceof COSString cosString) {
                    sb.append(decodeCosString(cosString, font));
                }
            }
            return sb.toString();
        }
        return "";
    }

    private String decodeCosString(COSString cosString, PDFont font) {
        if (font == null) {
            return cosString.getString();
        }
        byte[] bytes = cosString.getBytes();
        StringBuilder sb = new StringBuilder();
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            while (in.available() > 0) {
                int code = font.readCode(in);
                String unicode = font.toUnicode(code);
                if (unicode != null) {
                    sb.append(unicode);
                } else if (code >= 0x20 && code <= 0x7E) {
                    sb.append((char) code);
                }
            }
            if (!sb.isEmpty()) {
                return sb.toString();
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Falling back to raw COSString decoding: {}", e.getMessage());
        }
        return cosString.getString();
    }

    private static boolean isTextShowOperator(String opName) {
        return "Tj".equals(opName)
                || "TJ".equals(opName)
                || "'".equals(opName)
                || "\"".equals(opName);
    }

    private static boolean hasNonEmptyText(List<Object> operands) {
        if (operands.isEmpty()) {
            return false;
        }
        Object last = operands.get(operands.size() - 1);
        if (last instanceof COSString cosString) {
            return cosString.getBytes().length > 0;
        }
        if (last instanceof COSArray array) {
            for (COSBase item : array) {
                if (item instanceof COSString cosString && cosString.getBytes().length > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Matrix matrixOf(List<Object> operands) {
        if (operands.size() != 6) {
            return null;
        }
        float[] v = new float[6];
        for (int i = 0; i < 6; i++) {
            if (!(operands.get(i) instanceof COSNumber num)) {
                return null;
            }
            v[i] = num.floatValue();
        }
        return new Matrix(v[0], v[1], v[2], v[3], v[4], v[5]);
    }

    private static boolean containsWatermarkLabel(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("watermark") || value.contains("水印");
    }

    private static PDXObject getXObjectSafe(PDResources resources, COSName name) {
        try {
            return resources.getXObject(name);
        } catch (IOException e) {
            log.debug("Failed to read XObject {}: {}", name.getName(), e.getMessage());
            return null;
        }
    }

    private record FilterResult(
            List<Object> outputTokens, int removedCount, boolean streamModified) {}

    private record TextCommand(
            List<Object> operands,
            Operator operator,
            boolean isTextShow,
            boolean diagonalMatch,
            boolean transparentMatch,
            String decodedText) {}

    private static final class GraphicsState {
        Matrix ctm;
        float nonStrokingAlpha;
        float strokingAlpha;
        PDFont font;
        int textRenderingMode;

        GraphicsState(Matrix ctm) {
            this.ctm = ctm;
            this.nonStrokingAlpha = 1.0f;
            this.strokingAlpha = 1.0f;
            this.font = null;
            this.textRenderingMode = 0;
        }

        GraphicsState copy() {
            GraphicsState copy = new GraphicsState(ctm.clone());
            copy.nonStrokingAlpha = nonStrokingAlpha;
            copy.strokingAlpha = strokingAlpha;
            copy.font = font;
            copy.textRenderingMode = textRenderingMode;
            return copy;
        }
    }
}
