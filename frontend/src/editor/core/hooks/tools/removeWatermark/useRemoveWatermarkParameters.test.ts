// @vitest-environment jsdom
import { describe, expect, test } from "vitest";
import { renderHook, act } from "@testing-library/react";
import {
  useRemoveWatermarkParameters,
  defaultParameters,
  validateRemoveWatermarkParameters,
} from "@editor/hooks/tools/removeWatermark/useRemoveWatermarkParameters";
import {
  removeWatermarkToApiParams,
  removeWatermarkFromApiParams,
} from "@editor/hooks/tools/removeWatermark/useRemoveWatermarkOperation";

describe("useRemoveWatermarkParameters", () => {
  test("initializes with one-click default parameters", () => {
    const { result } = renderHook(() => useRemoveWatermarkParameters());

    expect(result.current.parameters).toStrictEqual(defaultParameters);
    expect(result.current.validateParameters()).toBe(true);
    expect(result.current.getEndpointName()).toBe("remove-watermark");
  });

  test("rejects empty strategy when all removal toggles are disabled and text is blank", () => {
    expect(
      validateRemoveWatermarkParameters({
        ...defaultParameters,
        removeDiagonalText: false,
        removeTransparentText: false,
        removeWatermarkObjects: false,
        watermarkText: "   ",
      }),
    ).toBe(false);
  });

  test("accepts custom watermarkText alone when automatic toggles are disabled", () => {
    expect(
      validateRemoveWatermarkParameters({
        ...defaultParameters,
        removeDiagonalText: false,
        removeTransparentText: false,
        removeWatermarkObjects: false,
        watermarkText: "CONFIDENTIAL",
      }),
    ).toBe(true);
  });

  test("maps opacity percentage between UI (1-99) and API (0.01-0.99)", () => {
    const apiParams = removeWatermarkToApiParams({
      ...defaultParameters,
      opacityThreshold: 60,
      watermarkText: "DRAFT",
    });
    expect(apiParams.opacityThreshold).toBe(0.6);
    expect(apiParams.watermarkText).toBe("DRAFT");

    const restored = removeWatermarkFromApiParams(apiParams);
    expect(restored.opacityThreshold).toBe(60);
    expect(restored.watermarkText).toBe("DRAFT");
  });

  test("updates parameters cleanly via hook", () => {
    const { result } = renderHook(() => useRemoveWatermarkParameters());

    act(() => {
      result.current.updateParameter("watermarkText", "内部资料");
    });

    expect(result.current.parameters.watermarkText).toBe("内部资料");
  });
});
