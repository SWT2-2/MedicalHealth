import { reactive } from "vue";
import { NAV_NODE_MAP } from "./pumchModel";
import { mapDepartmentToNodeId, mapMedicalItemToNodeId } from "./patientJourney";

export interface OpenNavigationOptions {
  /** Navigate directly to a known hospital map node ID (e.g. "f1_pharmacy") */
  nodeId?: string;
  /** Navigate directly to a clinical department by name (e.g. "心内科", "呼吸内科") */
  departmentName?: string;
  /** Navigate directly to an exam / lab / treatment item by name */
  taskName?: string;
  taskType?: "EXAM" | "LAB" | "TREATMENT";
  /** Optional patient-friendly destination label shown on the navigation card */
  label?: string;
}

export interface HospitalNavOverlayState {
  open: boolean;
  focusNodeId: string | null;
  focusLabel: string | null;
  currentNodeId: string;
  completedNodeIds: string[];
}

const navState = reactive<HospitalNavOverlayState>({
  open: false,
  focusNodeId: null,
  focusLabel: null,
  currentNodeId: "f1_entrance",
  completedNodeIds: []
});

/**
 * Shared composable that exposes indoor 3D hospital navigation as a cleanly callable
 * sub-feature for any module in the MedicalHealth patient workflow, preserving
 * check-in progress and current position seamlessly across overlay open/close.
 */
export function useHospitalNavigation() {
  function openNavigation(options?: OpenNavigationOptions) {
    let resolvedNodeId: string | null = null;
    let resolvedLabel: string | null = options?.label ?? null;

    if (options?.nodeId && NAV_NODE_MAP[options.nodeId]) {
      resolvedNodeId = options.nodeId;
      resolvedLabel = resolvedLabel || NAV_NODE_MAP[options.nodeId].shortName;
    } else if (options?.taskName) {
      resolvedNodeId = mapMedicalItemToNodeId(options.taskName, options.taskType);
      resolvedLabel = resolvedLabel || options.taskName;
    } else if (options?.departmentName) {
      resolvedNodeId = mapDepartmentToNodeId(options.departmentName);
      resolvedLabel = resolvedLabel || `${options.departmentName}诊区`;
    }

    navState.focusNodeId = resolvedNodeId;
    navState.focusLabel = resolvedLabel;
    navState.open = true;
  }

  function markNodeCompleted(nodeId: string) {
    if (!navState.completedNodeIds.includes(nodeId)) {
      navState.completedNodeIds = [...navState.completedNodeIds, nodeId];
    }
    navState.currentNodeId = nodeId;
  }

  function setCurrentNode(nodeId: string) {
    if (NAV_NODE_MAP[nodeId]) {
      navState.currentNodeId = nodeId;
    }
  }

  function resetNavProgress() {
    navState.completedNodeIds = [];
    navState.currentNodeId = "f1_entrance";
    navState.focusNodeId = null;
    navState.focusLabel = null;
  }

  function clearFocus() {
    navState.focusNodeId = null;
    navState.focusLabel = null;
  }

  function closeNavigation() {
    navState.open = false;
  }

  return {
    navState,
    openNavigation,
    markNodeCompleted,
    setCurrentNode,
    resetNavProgress,
    clearFocus,
    closeNavigation
  };
}
