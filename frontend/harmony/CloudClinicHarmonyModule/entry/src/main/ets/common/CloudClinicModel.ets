export type RegistrationStatus = 'TRIAGE_READY' | 'SCHEDULE_SELECTED' | 'REGISTERED' | 'PAYMENT_PENDING' | 'PAYMENT_PAID' | 'QUEUE_WAITING';

export interface PatientProfile {
  patientId: number;
  realName: string;
  phone: string;
  gender: string;
  age: number;
}

export interface TriageResult {
  sessionId: number;
  chiefComplaint: string;
  recommendedDepartment: string;
  recommendedDoctor: string;
  urgencyLevel: string;
  summary: string;
  ragHitSummary: string;
  aiCallStatus: string;
}

export interface RegistrationContext {
  registrationId: number;
  department: string;
  doctorName: string;
  scheduleTime: string;
  registrationNo: string;
  feeAmount: string;
  queueAheadCount: number;
  status: RegistrationStatus;
}

export interface ScheduleOption {
  scheduleId: number;
  department: string;
  doctorName: string;
  doctorTitle: string;
  scheduleTime: string;
  remainCount: number;
  feeAmount: string;
  matchReason: string;
  selected: boolean;
}

export interface QueueSnapshot {
  queueNo: string;
  aheadCount: number;
  estimatedWaitMinutes: number;
  currentCallingNo: string;
  windowName: string;
  noticeText: string;
}

export interface RegistrationStep {
  id: number;
  title: string;
  description: string;
  status: RegistrationStatus;
  actionText: string;
  timeText: string;
}

export interface RegistrationCardSummary {
  patientName: string;
  scheduleText: string;
  queueNo: string;
  pendingFeeCount: number;
  unreadNoticeCount: number;
  registrationStatus: string;
  queueAheadCount: number;
}

export interface ApiEndpointMapping {
  scene: string;
  method: string;
  path: string;
}

export class RegistrationStatusMapper {
  static label(status: RegistrationStatus): string {
    if (status === 'TRIAGE_READY') {
      return '已预问诊';
    }
    if (status === 'SCHEDULE_SELECTED') {
      return '已选号源';
    }
    if (status === 'REGISTERED') {
      return '已挂号';
    }
    if (status === 'PAYMENT_PENDING') {
      return '待支付';
    }
    if (status === 'PAYMENT_PAID') {
      return '已支付';
    }
    return '候诊中';
  }

  static color(status: RegistrationStatus): string {
    if (status === 'TRIAGE_READY') {
      return '#0F766E';
    }
    if (status === 'SCHEDULE_SELECTED') {
      return '#2563EB';
    }
    if (status === 'REGISTERED') {
      return '#0F766E';
    }
    if (status === 'PAYMENT_PENDING') {
      return '#B45309';
    }
    if (status === 'PAYMENT_PAID') {
      return '#0F766E';
    }
    return '#7C3AED';
  }

  static background(status: RegistrationStatus): string {
    if (status === 'TRIAGE_READY') {
      return '#E6F5F3';
    }
    if (status === 'SCHEDULE_SELECTED') {
      return '#EAF1FF';
    }
    if (status === 'REGISTERED') {
      return '#E6F5F3';
    }
    if (status === 'PAYMENT_PENDING') {
      return '#FFF3DB';
    }
    if (status === 'PAYMENT_PAID') {
      return '#E6F5F3';
    }
    return '#F0E9FF';
  }
}
