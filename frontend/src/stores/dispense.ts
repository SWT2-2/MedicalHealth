import { computed } from "vue";
import { defineStore } from "pinia";
import { pharmacyApi } from "../api/services";
import { useWorkflowStore } from "./workflow";

export const useDispenseStore = defineStore("dispense", () => {
  const workflow = useWorkflowStore();

  const orders = computed(() => workflow.dispenseOrders);
  const selectedOrder = computed(() => workflow.selectedDispenseOrder);

  async function refresh() {
    return workflow.refreshPharmacy();
  }

  async function refreshMine(token?: string) {
    workflow.dispenseOrders = await pharmacyApi.mine(token || workflow.patientToken);
    return workflow.dispenseOrders;
  }

  async function prepare(id: number, remarks?: string) {
    return pharmacyApi.prepare(id, remarks);
  }

  async function dispense(id: number, remarks?: string) {
    return pharmacyApi.dispense(id, remarks);
  }

  async function dispenseSelected() {
    return workflow.dispenseSelected();
  }

  async function returnOrder(id: number, reason?: string) {
    return pharmacyApi.returnOrder(id, reason);
  }

  async function completeReturn(id: number, data: Record<string, any> = {}) {
    return pharmacyApi.completeReturn(id, data);
  }

  async function refreshInventory() {
    return pharmacyApi.inventory();
  }

  return {
    orders,
    selectedOrder,
    refresh,
    refreshMine,
    prepare,
    dispense,
    dispenseSelected,
    returnOrder,
    completeReturn,
    refreshInventory
  };
});
