import { BaseParameters } from "@editor/types/parameters";
import {
  useBaseParameters,
  BaseParametersHook,
} from "@editor/hooks/tools/shared/useBaseParameters";

export interface RemoveWatermarkParameters extends BaseParameters {
  removeDiagonalText: boolean;
  minRotationAngle: number;
  removeTransparentText: boolean;
  // Stored as a 1-99 percentage in the UI and converted to 0.01-0.99 for the API.
  opacityThreshold: number;
  removeWatermarkObjects: boolean;
  watermarkText: string;
  caseSensitive: boolean;
}

export const defaultParameters: RemoveWatermarkParameters = {
  removeDiagonalText: true,
  minRotationAngle: 5,
  removeTransparentText: true,
  opacityThreshold: 75,
  removeWatermarkObjects: true,
  watermarkText: "",
  caseSensitive: false,
};

export type RemoveWatermarkParametersHook =
  BaseParametersHook<RemoveWatermarkParameters>;

export function validateRemoveWatermarkParameters(
  params: RemoveWatermarkParameters,
): boolean {
  const hasStrategy =
    params.removeDiagonalText ||
    params.removeTransparentText ||
    params.removeWatermarkObjects ||
    params.watermarkText.trim().length > 0;

  if (!hasStrategy) {
    return false;
  }

  if (
    params.removeDiagonalText &&
    (params.minRotationAngle < 1 || params.minRotationAngle > 44)
  ) {
    return false;
  }

  if (
    params.removeTransparentText &&
    (params.opacityThreshold < 1 || params.opacityThreshold > 99)
  ) {
    return false;
  }

  return true;
}

export const useRemoveWatermarkParameters =
  (): RemoveWatermarkParametersHook => {
    return useBaseParameters({
      defaultParameters,
      endpointName: "remove-watermark",
      validateFn: validateRemoveWatermarkParameters,
    });
  };
