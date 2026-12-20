import { useTranslation } from "react-i18next";
import { createToolFlow } from "@editor/components/tools/shared/createToolFlow";
import { BaseToolProps, ToolComponent } from "@editor/types/tool";
import { useBaseTool } from "@editor/hooks/tools/shared/useBaseTool";
import { useRemoveWatermarkParameters } from "@editor/hooks/tools/removeWatermark/useRemoveWatermarkParameters";
import { useRemoveWatermarkOperation } from "@editor/hooks/tools/removeWatermark/useRemoveWatermarkOperation";
import RemoveWatermarkSettings from "@editor/components/tools/removeWatermark/RemoveWatermarkSettings";
import { useRemoveWatermarkTips } from "@editor/components/tooltips/useRemoveWatermarkTips";

const RemoveWatermark = (props: BaseToolProps) => {
  const { t } = useTranslation();
  const tooltipContent = useRemoveWatermarkTips();

  const base = useBaseTool(
    "removeWatermark",
    useRemoveWatermarkParameters,
    useRemoveWatermarkOperation,
    props,
  );

  const settingsContent = (
    <RemoveWatermarkSettings
      parameters={base.params.parameters}
      onParameterChange={base.params.updateParameter}
      disabled={base.endpointLoading}
    />
  );

  const handleSettingsClick = () => {
    if (base.hasResults) {
      base.handleSettingsReset();
    }
  };

  return createToolFlow({
    files: {
      selectedFiles: base.selectedFiles,
      isCollapsed: base.hasResults,
    },
    steps: [
      {
        title: t("removeWatermark.settings.title", "Detection Rules"),
        isCollapsed: base.settingsCollapsed,
        onCollapsedClick: base.hasResults ? handleSettingsClick : undefined,
        content: settingsContent,
        tooltip: tooltipContent,
      },
    ],
    executeButton: {
      text: t("removeWatermark.submit", "Remove Watermark"),
      loadingText: t("loading"),
      onClick: base.handleExecute,
      isVisible: !base.hasResults,
      endpointEnabled: base.endpointEnabled,
      paramsValid: base.params.validateParameters(),
    },
    review: {
      isVisible: base.hasResults,
      operation: base.operation,
      title: t("removeWatermark.results.title", "Watermark Removal Results"),
      onFileClick: base.handleThumbnailClick,
      onUndo: base.handleUndo,
    },
  });
};

RemoveWatermark.tool = () => useRemoveWatermarkOperation;

export default RemoveWatermark as ToolComponent;
