import { useTranslation } from "react-i18next";
import { SidebarTooltipContent } from "@editor/types/tips";

export const useRemoveWatermarkTips = (): SidebarTooltipContent => {
  const { t } = useTranslation();

  return {
    header: {
      title: t("removeWatermark.tooltip.header.title", "Remove Watermark Overview"),
    },
    tips: [
      {
        title: t(
          "removeWatermark.tooltip.description.title",
          "Lossless electronic PDF watermark removal",
        ),
        description: t(
          "removeWatermark.tooltip.description.text",
          "Removes diagonal text, semi-transparent text, watermark layers, or specified watermark phrases directly from PDF objects without degrading page quality.",
        ),
        bullets: [
          t(
            "removeWatermark.tooltip.description.bullet1",
            "One-click defaults automatically strip diagonal and semi-transparent text watermarks",
          ),
          t(
            "removeWatermark.tooltip.description.bullet2",
            "Preserves normal horizontal/vertical text, tables, images, and layout 100% losslessly",
          ),
          t(
            "removeWatermark.tooltip.description.bullet3",
            "Optionally target exact watermark words or phrases if needed",
          ),
        ],
      },
    ],
  };
};
