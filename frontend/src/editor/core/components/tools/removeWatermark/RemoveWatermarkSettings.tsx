import { useId } from "react";
import {
  Checkbox,
  Group,
  NumberInput,
  Slider,
  Stack,
  Text,
  Textarea,
} from "@mantine/core";
import { useTranslation } from "react-i18next";
import { RemoveWatermarkParameters } from "@editor/hooks/tools/removeWatermark/useRemoveWatermarkParameters";

interface RemoveWatermarkSettingsProps {
  parameters: RemoveWatermarkParameters;
  onParameterChange: <K extends keyof RemoveWatermarkParameters>(
    key: K,
    value: RemoveWatermarkParameters[K],
  ) => void;
  disabled?: boolean;
}

const RemoveWatermarkSettings = ({
  parameters,
  onParameterChange,
  disabled = false,
}: RemoveWatermarkSettingsProps) => {
  const { t } = useTranslation();
  const opacityLabelId = useId();
  const opacityLabel = t(
    "removeWatermark.opacityThreshold.label",
    "Opacity Threshold",
  );

  return (
    <Stack gap="md" mt="xs">
      <Stack gap="xs">
        <Checkbox
          checked={parameters.removeDiagonalText}
          onChange={(event) =>
            onParameterChange("removeDiagonalText", event.currentTarget.checked)
          }
          disabled={disabled}
          label={t(
            "removeWatermark.removeDiagonalText.label",
            "Remove diagonal / rotated text",
          )}
          description={t(
            "removeWatermark.removeDiagonalText.desc",
            "Strips tilted selectable watermark text while keeping horizontal and vertical text untouched.",
          )}
        />

        {parameters.removeDiagonalText && (
          <NumberInput
            label={t(
              "removeWatermark.minRotationAngle.label",
              "Minimum tilt angle (degrees)",
            )}
            value={parameters.minRotationAngle}
            onChange={(value) =>
              onParameterChange(
                "minRotationAngle",
                typeof value === "number" ? value : 5,
              )
            }
            min={1}
            max={44}
            step={1}
            suffix="°"
            size="sm"
            disabled={disabled}
          />
        )}
      </Stack>

      <Stack gap="xs">
        <Checkbox
          checked={parameters.removeTransparentText}
          onChange={(event) =>
            onParameterChange(
              "removeTransparentText",
              event.currentTarget.checked,
            )
          }
          disabled={disabled}
          label={t(
            "removeWatermark.removeTransparentText.label",
            "Remove semi-transparent text",
          )}
          description={t(
            "removeWatermark.removeTransparentText.desc",
            "Removes text drawn with reduced opacity, including horizontal watermarks.",
          )}
        />

        {parameters.removeTransparentText && (
          <Stack gap={4}>
            <Text id={opacityLabelId} size="sm" fw={500}>
              {opacityLabel}
            </Text>
            <Group align="center" wrap="wrap" gap="sm">
              <NumberInput
                aria-labelledby={opacityLabelId}
                value={parameters.opacityThreshold}
                onChange={(value) =>
                  onParameterChange(
                    "opacityThreshold",
                    typeof value === "number" ? value : 75,
                  )
                }
                min={1}
                max={99}
                step={5}
                size="sm"
                rightSection="%"
                style={{ width: "84px", flexShrink: 0 }}
                disabled={disabled}
              />
              <Slider
                value={parameters.opacityThreshold}
                onChange={(value) => onParameterChange("opacityThreshold", value)}
                min={1}
                max={99}
                step={1}
                style={{ flex: "1 1 140px" }}
                disabled={disabled}
                thumbLabel={opacityLabel}
              />
            </Group>
          </Stack>
        )}
      </Stack>

      <Checkbox
        checked={parameters.removeWatermarkObjects}
        onChange={(event) =>
          onParameterChange(
            "removeWatermarkObjects",
            event.currentTarget.checked,
          )
        }
        disabled={disabled}
        label={t(
          "removeWatermark.removeWatermarkObjects.label",
          "Remove PDF watermark layers & annotations",
        )}
        description={t(
          "removeWatermark.removeWatermarkObjects.desc",
          "Removes standard PDF watermark annotations, Artifact/Watermark blocks, and watermark layers.",
        )}
      />

      <Stack gap="xs">
        <Textarea
          label={t(
            "removeWatermark.watermarkText.label",
            "Specific watermark text (optional)",
          )}
          description={t(
            "removeWatermark.watermarkText.desc",
            "Enter specific text or keywords to strip (separate multiple entries with commas or new lines).",
          )}
          placeholder={t(
            "removeWatermark.watermarkText.placeholder",
            "e.g. CONFIDENTIAL, DRAFT",
          )}
          value={parameters.watermarkText}
          onChange={(event) =>
            onParameterChange("watermarkText", event.currentTarget.value)
          }
          minRows={2}
          autosize
          disabled={disabled}
        />

        {parameters.watermarkText.trim().length > 0 && (
          <Checkbox
            checked={parameters.caseSensitive}
            onChange={(event) =>
              onParameterChange("caseSensitive", event.currentTarget.checked)
            }
            disabled={disabled}
            label={t(
              "removeWatermark.caseSensitive.label",
              "Case-sensitive text match",
            )}
          />
        )}
      </Stack>
    </Stack>
  );
};

export default RemoveWatermarkSettings;
