import { computed } from "vue";
import { defineStore } from "pinia";
import { useWorkflowStore } from "./workflow";
import type { QueueTicket, RegistrationRecord } from "../types";

export const useQueueStore = defineStore("queue", () => {
  const workflow = useWorkflowStore();

  const tickets = computed(() => workflow.queue);
  const currentTicket = computed(() => workflow.queueTicket);
  const currentRegistration = computed(() => workflow.registration);

  async function refresh() {
    return workflow.refreshQueue();
  }

  async function callAndAccept(registration?: RegistrationRecord) {
    return workflow.callAndAccept(registration);
  }

  async function call(ticket: QueueTicket) {
    return workflow.callQueueTicket(ticket);
  }

  async function skip(ticket: QueueTicket) {
    return workflow.skipQueueTicket(ticket);
  }

  async function recall(ticket: QueueTicket) {
    return workflow.recallQueueTicket(ticket);
  }

  async function accept(ticket: QueueTicket) {
    return workflow.acceptQueueTicket(ticket);
  }

  async function complete(ticket: QueueTicket) {
    return workflow.completeQueueTicket(ticket);
  }

  return {
    tickets,
    currentTicket,
    currentRegistration,
    refresh,
    callAndAccept,
    call,
    skip,
    recall,
    accept,
    complete
  };
});
