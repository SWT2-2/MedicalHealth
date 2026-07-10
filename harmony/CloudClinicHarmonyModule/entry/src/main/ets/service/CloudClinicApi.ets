import { ApiEndpointMapping } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';

export interface TriageConsultRequest {
  chiefComplaint: string;
  symptomDuration: string;
  historyText: string;
  expectation: string;
}

export interface ApiRequestDescriptor {
  baseUrl: string;
  method: string;
  path: string;
  requiresToken: boolean;
  idempotencyScene: string;
}

export interface CreateRegistrationRequest {
  patientId: number;
  scheduleId: number;
  preConsultationSessionId: number;
}

export interface PayRegistrationFeeRequest {
  chargeBillId: number;
  registrationId: number;
}

export class CloudClinicApi {
  static readonly frontendBaseUrl: string = 'http://162.243.120.49:15173';

  static patientLogin(): ApiRequestDescriptor {
    return {
      baseUrl: CloudClinicApi.frontendBaseUrl,
      method: 'POST',
      path: '/api/patient/login',
      requiresToken: false,
      idempotencyScene: ''
    };
  }

  static triageConsult(request: TriageConsultRequest): ApiRequestDescriptor {
    const hasChiefComplaint: boolean = request.chiefComplaint.trim().length > 0;
    return {
      baseUrl: CloudClinicApi.frontendBaseUrl,
      method: 'POST',
      path: '/api/triage/consult',
      requiresToken: true,
      idempotencyScene: hasChiefComplaint ? 'registration-triage' : 'registration-triage-empty'
    };
  }

  static availableSchedules(): ApiRequestDescriptor {
    return {
      baseUrl: CloudClinicApi.frontendBaseUrl,
      method: 'GET',
      path: '/api/catalog/schedules/available',
      requiresToken: true,
      idempotencyScene: ''
    };
  }

  static createRegistration(request: CreateRegistrationRequest): ApiRequestDescriptor {
    const hasPreConsultation: boolean = request.preConsultationSessionId > 0;
    return {
      baseUrl: CloudClinicApi.frontendBaseUrl,
      method: 'POST',
      path: '/api/registrations',
      requiresToken: true,
      idempotencyScene: hasPreConsultation ? 'patient-registration' : 'patient-registration-direct'
    };
  }

  static payRegistrationFee(request: PayRegistrationFeeRequest): ApiRequestDescriptor {
    const hasChargeBill: boolean = request.chargeBillId > 0 && request.registrationId > 0;
    return {
      baseUrl: CloudClinicApi.frontendBaseUrl,
      method: 'POST',
      path: '/api/billing/charge-bills/{id}/pay',
      requiresToken: true,
      idempotencyScene: hasChargeBill ? 'registration-fee-payment' : 'registration-fee-payment-empty'
    };
  }

  static queueSnapshot(): ApiRequestDescriptor {
    return {
      baseUrl: CloudClinicApi.frontendBaseUrl,
      method: 'GET',
      path: '/api/registrations/queue',
      requiresToken: true,
      idempotencyScene: ''
    };
  }

  static mappings(): ApiEndpointMapping[] {
    return CloudClinicStore.endpointMappings();
  }
}
