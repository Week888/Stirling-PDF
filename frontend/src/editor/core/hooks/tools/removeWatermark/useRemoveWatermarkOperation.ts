import { useTranslation } from "react-i18next";
import {
  useToolOperation,
  defineSingleFileTool,
} from "@editor/hooks/tools/shared/useToolOperation";
import {
  objectToFormData,
  type ToolApiParams,
  type ToolEndpoint,
} from "@editor/hooks/tools/shared/toolApiMapping";
import { createStandardErrorHandler } from "@editor/utils/toolErrorHandler";
import {
  validateRemoveWatermarkParameters,
  RemoveWatermarkParameters,
  defaultParameters,
} from "@editor/hooks/tools/removeWatermark/useRemoveWatermarkParameters";

const ENDPOINT = "/api/v1/security/remove-watermark" satisfies ToolEndpoint;
type RemoveWatermarkApiParams = ToolApiParams[typeof ENDPOINT];

export const removeWatermarkToApiParams = (
  parameters: RemoveWatermarkParameters,
): RemoveWatermarkApiParams => {
  const apiParams: RemoveWatermarkApiParams = {
    removeDiagonalText: parameters.removeDiagonalText,
    minRotationAngle: parameters.minRotationAngle,
    removeTransparentText: parameters.removeTransparentText,
    opacityThreshold: Math.min(0.99, Math.max(0.01, parameters.opacityThreshold / 100)),
    removeWatermarkObjects: parameters.removeWatermarkObjects,
    caseSensitive: parameters.caseSensitive,
  };

  if (parameters.watermarkText.trim().length > 0) {
    apiParams.watermarkText = parameters.watermarkText;
  }

  return apiParams;
};

export const removeWatermarkFromApiParams = (
  apiParams: RemoveWatermarkApiParams,
): Partial<RemoveWatermarkParameters> => {
  const result: Partial<RemoveWatermarkParameters> = {
    removeDiagonalText:
      apiParams.removeDiagonalText ?? defaultParameters.removeDiagonalText,
    minRotationAngle:
      apiParams.minRotationAngle ?? defaultParameters.minRotationAngle,
    removeTransparentText:
      apiParams.removeTransparentText ?? defaultParameters.removeTransparentText,
    removeWatermarkObjects:
      apiParams.removeWatermarkObjects ?? defaultParameters.removeWatermarkObjects,
    watermarkText: apiParams.watermarkText ?? defaultParameters.watermarkText,
    caseSensitive: apiParams.caseSensitive ?? defaultParameters.caseSensitive,
  };

  if (apiParams.opacityThreshold !== undefined) {
    result.opacityThreshold = Math.round(apiParams.opacityThreshold * 100);
  }

  return result;
};

export const buildRemoveWatermarkFormData = (
  parameters: RemoveWatermarkParameters,
  file: File,
): FormData =>
  objectToFormData(removeWatermarkToApiParams(parameters), { fileInput: file });

export const removeWatermarkOperationConfig = defineSingleFileTool({
  validateParams: validateRemoveWatermarkParameters,
  buildFormData: buildRemoveWatermarkFormData,
  toApiParams: removeWatermarkToApiParams,
  fromApiParams: removeWatermarkFromApiParams,
  operationType: "removeWatermark",
  endpoint: ENDPOINT,
  defaultParameters,
});

export const useRemoveWatermarkOperation = () => {
  const { t } = useTranslation();

  return useToolOperation<RemoveWatermarkParameters>({
    ...removeWatermarkOperationConfig,
    getErrorMessage: createStandardErrorHandler(
      t(
        "removeWatermark.error.failed",
        "An error occurred while removing watermarks from the PDF.",
      ),
    ),
  });
};
