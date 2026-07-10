import { ApiEndpointMapping, PatientProfile, QueueSnapshot, RegistrationCardSummary, RegistrationContext, RegistrationStep, ScheduleOption, TriageResult } from './CloudClinicModel';

export class CloudClinicStore {
  static patient(): PatientProfile {
    return {
      patientId: 10086,
      realName: '王明',
      phone: '13800000001',
      gender: '男',
      age: 32
    };
  }

  static triageResult(): TriageResult {
    return {
      sessionId: 2026070401,
      chiefComplaint: '咳嗽、咽痛、低热两天，夜间症状加重',
      recommendedDepartment: '呼吸内科',
      recommendedDoctor: '李医生',
      urgencyLevel: '普通门诊',
      summary: 'AI 预问诊根据主诉、持续时间和伴随症状，生成挂号前摘要，并推荐呼吸内科上午号源。',
      ragHitSummary: '命中常见呼吸道感染、发热就诊建议、咽痛用药注意事项等知识片段。',
      aiCallStatus: 'COMPLETED'
    };
  }

  static registrationContext(): RegistrationContext {
    return {
      registrationId: 2026070801,
      department: '呼吸内科',
      doctorName: '李医生',
      scheduleTime: '今日 09:30',
      registrationNo: 'GH202607080017',
      feeAmount: '15.00',
      queueAheadCount: 3,
      status: 'PAYMENT_PENDING'
    };
  }

  static recommendedSchedules(): ScheduleOption[] {
    return [
      {
        scheduleId: 9001,
        department: '呼吸内科',
        doctorName: '李医生',
        doctorTitle: '主任医师',
        scheduleTime: '今日 09:30',
        remainCount: 6,
        feeAmount: '15.00',
        matchReason: '与咳嗽、咽痛、低热症状匹配度高',
        selected: true
      },
      {
        scheduleId: 9002,
        department: '呼吸内科',
        doctorName: '周医生',
        doctorTitle: '副主任医师',
        scheduleTime: '今日 10:10',
        remainCount: 3,
        feeAmount: '12.00',
        matchReason: '同科室较近时段，适合普通门诊',
        selected: false
      },
      {
        scheduleId: 9003,
        department: '全科医学科',
        doctorName: '陈医生',
        doctorTitle: '主治医师',
        scheduleTime: '今日 14:00',
        remainCount: 9,
        feeAmount: '10.00',
        matchReason: '可作为症状较轻时的备选号源',
        selected: false
      }
    ];
  }

  static defaultSchedule(): ScheduleOption {
    return {
      scheduleId: 9001,
      department: '呼吸内科',
      doctorName: '李医生',
      doctorTitle: '主任医师',
      scheduleTime: '今日 09:30',
      remainCount: 6,
      feeAmount: '15.00',
      matchReason: '与咳嗽、咽痛、低热症状匹配度高',
      selected: true
    };
  }

  static queueSnapshot(): QueueSnapshot {
    return {
      queueNo: 'A017',
      aheadCount: 3,
      estimatedWaitMinutes: 18,
      currentCallingNo: 'A014',
      windowName: '呼吸内科 2 诊室',
      noticeText: '支付成功后已进入候诊队列，请在叫号前 10 分钟到达诊区。'
    };
  }

  static registrationSteps(): RegistrationStep[] {
    return [
      {
        id: 1,
        title: '挂号前预问诊',
        description: '患者在挂号前填写主诉、持续时间和既往史，AI 摘要会绑定到本次挂号单。',
        status: 'TRIAGE_READY',
        actionText: '查看摘要',
        timeText: '08:36'
      },
      {
        id: 2,
        title: '选择推荐号源',
        description: '根据分诊结果筛选呼吸内科可挂号排班，患者可以确认医生、时段和挂号费。',
        status: 'SCHEDULE_SELECTED',
        actionText: '查看号源',
        timeText: '08:40'
      },
      {
        id: 3,
        title: '生成挂号记录',
        description: '提交挂号请求后生成挂号编号 GH202607080017，并同步到 MedicalHealth 挂号服务。',
        status: 'REGISTERED',
        actionText: '查看挂号单',
        timeText: '08:42'
      },
      {
        id: 4,
        title: '挂号费支付',
        description: '挂号费 15.00 元待支付，支付成功后进入候诊队列并触发通知提醒。',
        status: 'PAYMENT_PENDING',
        actionText: '支付挂号费',
        timeText: '待处理'
      },
      {
        id: 5,
        title: '候诊队列提醒',
        description: '候诊号 A017，前方还有 3 位患者，队列变化通过万能卡片和通知服务同步。',
        status: 'QUEUE_WAITING',
        actionText: '查看队列',
        timeText: '09:10'
      }
    ];
  }

  static cardSummary(): RegistrationCardSummary {
    return {
      patientName: '王明',
      scheduleText: '呼吸内科 今日 09:30',
      queueNo: 'A017',
      pendingFeeCount: 1,
      unreadNoticeCount: 2,
      registrationStatus: '挂号费待支付',
      queueAheadCount: 3
    };
  }

  static endpointMappings(): ApiEndpointMapping[] {
    return [
      { scene: '患者登录', method: 'POST', path: '/api/patient/login' },
      { scene: '挂号前预问诊', method: 'POST', path: '/api/triage/consult' },
      { scene: '挂号号源查询', method: 'GET', path: '/api/catalog/schedules/available' },
      { scene: '提交患者挂号', method: 'POST', path: '/api/registrations' },
      { scene: '挂号单查询', method: 'GET', path: '/api/registrations' },
      { scene: '挂号费支付', method: 'POST', path: '/api/billing/charge-bills/{id}/pay' },
      { scene: '候诊队列', method: 'GET', path: '/api/registrations/queue' },
      { scene: '挂号通知补拉', method: 'GET', path: '/api/notifications/**' }
    ];
  }
}
