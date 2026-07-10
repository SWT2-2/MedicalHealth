import { QueueSnapshot, RegistrationContext, RegistrationStep, ScheduleOption } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';

@Entry
@Component
struct MultiDevicePreview {
  @State registration: RegistrationContext = CloudClinicStore.registrationContext();
  @State schedules: ScheduleOption[] = CloudClinicStore.recommendedSchedules();
  @State steps: RegistrationStep[] = CloudClinicStore.registrationSteps();
  @State queue: QueueSnapshot = CloudClinicStore.queueSnapshot();

  build() {
    Navigation() {
      Scroll() {
        Column({ space: 18 }) {
          this.Header()
          this.TabletPreview()
          this.PhonePreview()
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: 18, bottom: 28 })
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F4F8F7')
    }
    .title('多端适配')
    .mode(NavigationMode.Stack)
  }

  @Builder
  Header() {
    Column({ space: 8 }) {
      Text('一次开发，多端部署')
        .fontSize(26)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
      Text('同一套挂号数据模型在手机端采用单列流程，在平板端采用左流程右详情。')
        .fontSize(14)
        .lineHeight(22)
        .fontColor('#D7F7F1')
    }
    .width('100%')
    .alignItems(HorizontalAlign.Start)
    .padding(20)
    .backgroundColor('#102F2D')
    .borderRadius(28)
    .shadow({ radius: 18, color: '#220F2F2D', offsetY: 8 })
  }

  @Builder
  TabletPreview() {
    Column({ space: 12 }) {
      this.SectionHeader('平板端分栏布局', '左侧流程导航，右侧展示号源与候诊详情')
      Row({ space: 12 }) {
        Column({ space: 8 }) {
          ForEach(this.steps.slice(0, 4), (step: RegistrationStep) => {
            Text(step.title)
              .width('100%')
              .fontSize(13)
              .fontColor('#14202B')
              .padding(10)
              .backgroundColor('#F8FAFC')
              .borderRadius(12)
          }, (step: RegistrationStep) => `${step.id}`)
        }
        .width(136)
        .padding(10)
        .backgroundColor('#FFFFFF')
        .borderRadius(18)

        Column({ space: 10 }) {
          Text(`${this.registration.department} · ${this.registration.doctorName}`)
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#14202B')
          Text(`${this.registration.scheduleTime}  挂号费 ${this.registration.feeAmount} 元`)
            .fontSize(13)
            .fontColor('#64748B')
          Text(`候诊号 ${this.queue.queueNo}，前方 ${this.queue.aheadCount} 位，预计等待 ${this.queue.estimatedWaitMinutes} 分钟。`)
            .fontSize(13)
            .lineHeight(20)
            .fontColor('#475569')
            .padding(12)
            .backgroundColor('#F8FAFC')
            .borderRadius(14)
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
        .padding(14)
        .backgroundColor('#FFFFFF')
        .borderRadius(18)
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
  }

  @Builder
  PhonePreview() {
    Column({ space: 12 }) {
      this.SectionHeader('手机端单列布局', '适合患者快速完成挂号办理')
      ForEach(this.schedules, (option: ScheduleOption) => {
        Row() {
          Column({ space: 3 }) {
            Text(`${option.department} · ${option.doctorName}`)
              .fontSize(15)
              .fontWeight(FontWeight.Bold)
              .fontColor('#14202B')
            Text(`${option.scheduleTime}  剩余 ${option.remainCount} 个号`)
              .fontSize(12)
              .fontColor('#64748B')
          }
          .layoutWeight(1)
          .alignItems(HorizontalAlign.Start)
          Text(option.selected ? '当前' : '可选')
            .fontSize(12)
            .fontColor(option.selected ? '#FFFFFF' : '#0F766E')
            .backgroundColor(option.selected ? '#0F766E' : '#E6F5F3')
            .padding({ left: 10, right: 10, top: 4, bottom: 4 })
            .borderRadius(12)
        }
        .width('100%')
        .padding(12)
        .backgroundColor('#F8FAFC')
        .borderRadius(16)
      }, (option: ScheduleOption) => `${option.scheduleId}`)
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
}
