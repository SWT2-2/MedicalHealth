import { ApiRequestDescriptor, CloudClinicApi } from '../service/CloudClinicApi';
import { QueueSnapshot, RegistrationContext, RegistrationStatusMapper, RegistrationStep } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';

@Entry
@Component
struct VisitTimeline {
  @State registration: RegistrationContext = CloudClinicStore.registrationContext();
  @State steps: RegistrationStep[] = CloudClinicStore.registrationSteps();
  @State queue: QueueSnapshot = CloudClinicStore.queueSnapshot();
  @State paymentDone: boolean = false;
  @State paymentEndpoint: ApiRequestDescriptor = CloudClinicApi.payRegistrationFee({
    chargeBillId: 7001001,
    registrationId: 2026070801
  });

  private payRegistrationFee(): void {
    this.paymentDone = true;
    this.registration = {
      registrationId: this.registration.registrationId,
      department: this.registration.department,
      doctorName: this.registration.doctorName,
      scheduleTime: this.registration.scheduleTime,
      registrationNo: this.registration.registrationNo,
      feeAmount: this.registration.feeAmount,
      queueAheadCount: this.registration.queueAheadCount,
      status: 'QUEUE_WAITING'
    };
    this.steps = this.steps.map((step: RegistrationStep): RegistrationStep => {
      if (step.id === 4) {
        return {
          id: step.id,
          title: step.title,
          description: '挂号费已支付，收费服务已回写支付状态并触发候诊队列更新。',
          status: 'PAYMENT_PAID',
          actionText: '已支付',
          timeText: '08:45'
        };
      }
      if (step.id === 5) {
        return {
          id: step.id,
          title: step.title,
          description: `候诊号 ${this.queue.queueNo}，当前叫号 ${this.queue.currentCallingNo}，预计等待 ${this.queue.estimatedWaitMinutes} 分钟。`,
          status: 'QUEUE_WAITING',
          actionText: '查看队列',
          timeText: '09:10'
        };
      }
      return step;
    });
  }

  build() {
    Navigation() {
      Scroll() {
        Column({ space: 16 }) {
          this.Summary()
          this.PaymentPanel()
          this.QueuePanel()
          this.StepList()
          this.EndpointPanel()
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: 18, bottom: 28 })
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F4F8F7')
    }
    .title('患者挂号流程')
    .mode(NavigationMode.Stack)
  }

  @Builder
  Summary() {
    Column({ space: 12 }) {
      Row() {
        Column({ space: 6 }) {
          Text('本次挂号流程')
            .fontSize(25)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text(`${this.registration.department} ${this.registration.doctorName} · ${this.registration.scheduleTime}`)
            .fontSize(14)
            .fontColor('#D7F7F1')
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Text(RegistrationStatusMapper.label(this.registration.status))
          .fontSize(13)
          .fontColor('#0F3B36')
          .backgroundColor('#D7F7F1')
          .padding({ left: 12, right: 12, top: 6, bottom: 6 })
          .borderRadius(16)
      }
      .width('100%')

      Text(`挂号单 ${this.registration.registrationNo}，当前前方还有 ${this.queue.aheadCount} 位患者。`)
        .fontSize(14)
        .lineHeight(22)
        .fontColor('#FFFFFF')
    }
    .width('100%')
    .padding(20)
    .backgroundColor('#102F2D')
    .borderRadius(28)
    .shadow({ radius: 18, color: '#220F2F2D', offsetY: 8 })
  }

  @Builder
  PaymentPanel() {
    Column({ space: 12 }) {
      this.SectionHeader('挂号费支付', this.paymentDone ? '支付状态已回写' : '待支付挂号费')
      Row({ space: 10 }) {
        this.MetricTile('金额', `${this.registration.feeAmount} 元`)
        this.MetricTile('支付状态', this.paymentDone ? '已支付' : '待支付')
      }
      .width('100%')
      Button(this.paymentDone ? '支付完成' : '模拟支付挂号费')
        .width('100%')
        .height(44)
        .fontSize(15)
        .fontColor('#FFFFFF')
        .backgroundColor(this.paymentDone ? '#94A3B8' : '#B45309')
        .borderRadius(16)
        .onClick(() => {
          if (!this.paymentDone) {
            this.payRegistrationFee();
          }
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  QueuePanel() {
    Column({ space: 12 }) {
      this.SectionHeader('候诊队列', this.queue.windowName)
      Row({ space: 10 }) {
        this.MetricTile('候诊号', this.queue.queueNo)
        this.MetricTile('当前叫号', this.queue.currentCallingNo)
      }
      .width('100%')
      Row({ space: 10 }) {
        this.MetricTile('前方人数', `${this.queue.aheadCount} 位`)
        this.MetricTile('预计等待', `${this.queue.estimatedWaitMinutes} 分钟`)
      }
      .width('100%')
      Text(this.queue.noticeText)
        .fontSize(13)
        .lineHeight(20)
        .fontColor('#475569')
        .padding(12)
        .backgroundColor('#F8FAFC')
        .borderRadius(16)
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  StepList() {
    Column({ space: 12 }) {
      this.SectionHeader('状态流转', '与 MedicalHealth 后端状态保持一致')
      ForEach(this.steps, (step: RegistrationStep) => {
        this.StepCard(step)
      }, (step: RegistrationStep) => `${step.id}`)
    }
    .width('100%')
  }

  @Builder
  StepCard(step: RegistrationStep) {
    Column({ space: 12 }) {
      Row() {
        Column({ space: 4 }) {
          Text(step.title)
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#14202B')
          Text(step.timeText)
            .fontSize(12)
            .fontColor('#64748B')
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        Text(RegistrationStatusMapper.label(step.status))
          .fontSize(12)
          .fontColor(RegistrationStatusMapper.color(step.status))
          .backgroundColor(RegistrationStatusMapper.background(step.status))
          .padding({ left: 10, right: 10, top: 5, bottom: 5 })
          .borderRadius(14)
      }
      Text(step.description)
        .fontSize(14)
        .lineHeight(22)
        .fontColor('#475569')
      Button(step.id === 4 && !this.paymentDone ? '支付挂号费' : step.actionText)
        .width('100%')
        .height(38)
        .fontSize(14)
        .fontColor('#FFFFFF')
        .backgroundColor(RegistrationStatusMapper.color(step.status))
        .borderRadius(14)
        .onClick(() => {
          if (step.id === 4 && !this.paymentDone) {
            this.payRegistrationFee();
          }
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  EndpointPanel() {
    Column({ space: 8 }) {
      this.SectionHeader('支付与队列接口', '用于报告展示真实系统衔接')
      Text(`${this.paymentEndpoint.method} ${this.paymentEndpoint.path}`)
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .fontColor('#0F766E')
      Text(`幂等场景：${this.paymentEndpoint.idempotencyScene}`)
        .fontSize(13)
        .fontColor('#64748B')
      Text('候诊队列：GET /api/registrations/queue')
        .fontSize(13)
        .fontColor('#64748B')
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
  }

  @Builder
  SectionHeader(title: string, desc: string) {
    Column({ space: 3 }) {
      Text(title)
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#14202B')
      Text(desc)
        .fontSize(12)
        .fontColor('#64748B')
    }
    .width('100%')
    .alignItems(HorizontalAlign.Start)
  }

  @Builder
  MetricTile(label: string, value: string) {
    Column({ space: 4 }) {
      Text(label)
        .fontSize(12)
        .fontColor('#64748B')
      Text(value)
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor('#14202B')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
    }
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Start)
    .padding(12)
    .backgroundColor('#F8FAFC')
    .borderRadius(16)
  }
}
