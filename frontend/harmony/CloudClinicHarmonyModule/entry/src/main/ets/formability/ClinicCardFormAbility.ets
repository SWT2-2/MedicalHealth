import { Want } from '@kit.AbilityKit';
import { formBindingData, FormExtensionAbility, formProvider } from '@kit.FormKit';
import { RegistrationCardSummary } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';

interface ClinicCardData {
  patientName: string;
  scheduleText: string;
  queueNo: string;
  pendingFeeCount: number;
  unreadNoticeCount: number;
  registrationStatus: string;
  queueAheadCount: number;
}

export default class ClinicCardFormAbility extends FormExtensionAbility {
  onAddForm(want: Want) {
    return formBindingData.createFormBindingData(this.buildCardData());
  }

  onUpdateForm(formId: string): void {
    formProvider.updateForm(formId, formBindingData.createFormBindingData(this.buildCardData()));
  }

  private buildCardData(): ClinicCardData {
    const summary: RegistrationCardSummary = CloudClinicStore.cardSummary();
    return {
      patientName: summary.patientName,
      scheduleText: summary.scheduleText,
      queueNo: summary.queueNo,
      pendingFeeCount: summary.pendingFeeCount,
      unreadNoticeCount: summary.unreadNoticeCount,
      registrationStatus: summary.registrationStatus,
      queueAheadCount: summary.queueAheadCount
    };
  }
}
