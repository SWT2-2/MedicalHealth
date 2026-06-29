import { computed } from "vue";
import { defineStore } from "pinia";
import { billingApi } from "../api/services";
import { useWorkflowStore } from "./workflow";
import type { ChargeBill } from "../types";

export const usePaymentStore = defineStore("payment", () => {
  const workflow = useWorkflowStore();

  const bills = computed(() => workflow.bills);
  const unpaidBills = computed(() => workflow.unpaidBills);
  const paidBills = computed(() => workflow.paidBills);

  async function refresh(usePatient = false, params: Record<string, any> = {}) {
    return workflow.refreshBills(usePatient, params);
  }

  async function refreshCurrentVisit(options: { usePatientToken?: boolean; allowStaffQuery?: boolean; status?: string } = {}) {
    return workflow.refreshCurrentVisitBills(options);
  }

  async function pay(bill?: ChargeBill, usePatient = true) {
    return workflow.payBill(bill, usePatient);
  }

  async function refund(id: number, amount: number, reason?: string) {
    return billingApi.refund(id, amount, reason);
  }

  async function approveRefund(id: number, note?: string) {
    return billingApi.approveRefund(id, note);
  }

  async function rejectRefund(id: number, rejectReason?: string) {
    return billingApi.rejectRefund(id, rejectReason);
  }

  async function manualCloseRefund(id: number, reason?: string, allowArchive = true) {
    return billingApi.manualCloseRefund(id, reason, allowArchive);
  }

  async function createSettlement(settlementDate: string) {
    return billingApi.createSettlement(settlementDate);
  }

  async function confirmSettlement(id: number) {
    return billingApi.confirmSettlement(id);
  }

  return {
    bills,
    unpaidBills,
    paidBills,
    refresh,
    refreshCurrentVisit,
    pay,
    refund,
    approveRefund,
    rejectRefund,
    manualCloseRefund,
    createSettlement,
    confirmSettlement
  };
});
