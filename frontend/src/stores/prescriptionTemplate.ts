import { computed, ref } from "vue";
import { defineStore } from "pinia";
import { catalogApi } from "../api/services";
import type { PrescriptionTemplateCatalogItem } from "../types";

export const usePrescriptionTemplateStore = defineStore("prescription-template", () => {
  const templates = ref<PrescriptionTemplateCatalogItem[]>([]);
  const selected = ref<PrescriptionTemplateCatalogItem>();
  const loading = ref(false);

  const publicTemplates = computed(() => templates.value.filter((item) => item.scope === "PUBLIC"));
  const enabledTemplates = computed(() => templates.value.filter((item) => item.status === "ENABLED"));

  async function refresh(params: Record<string, any> = {}) {
    loading.value = true;
    try {
      const page = await catalogApi.prescriptionTemplates(params);
      templates.value = page.items || [];
      selected.value = selected.value
        ? templates.value.find((item) => item.id === selected.value?.id) || selected.value
        : templates.value[0];
      return templates.value;
    } finally {
      loading.value = false;
    }
  }

  async function loadDetail(id: number) {
    selected.value = await catalogApi.prescriptionTemplateDetail(id);
    return selected.value;
  }

  async function create(data: any) {
    const template = await catalogApi.createPrescriptionTemplate(data);
    templates.value = [template, ...templates.value.filter((item) => item.id !== template.id)];
    selected.value = template;
    return template;
  }

  async function update(id: number, data: any) {
    const template = await catalogApi.updatePrescriptionTemplate(id, data);
    templates.value = [template, ...templates.value.filter((item) => item.id !== template.id)];
    selected.value = template;
    return template;
  }

  async function disable(id: number) {
    const template = await catalogApi.disablePrescriptionTemplate(id);
    templates.value = templates.value.map((item) => item.id === template.id ? template : item);
    selected.value = template;
    return template;
  }

  return {
    templates,
    selected,
    loading,
    publicTemplates,
    enabledTemplates,
    refresh,
    loadDetail,
    create,
    update,
    disable
  };
});
