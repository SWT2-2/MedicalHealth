import { router } from '@kit.ArkUI';
import { PatientProfile, QueueSnapshot, RegistrationCardSummary, RegistrationContext, RegistrationStatusMapper, RegistrationStep, ScheduleOption, TriageResult } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';

@Entry
@Component
struct Index {
  @State patient: PatientProfile = CloudClinicStore.patient();
  @State triage: TriageResult = CloudClinicStore.triageResult();
  @State registration: RegistrationContext = CloudClinicStore.registrationContext();
  @State cardSummary: RegistrationCardSummary = CloudClinicStore.cardSummary();
  @State steps: RegistrationStep[] = CloudClinicStore.registrationSteps();
  @State schedules: ScheduleOption[] = CloudClinicStore.recommendedSchedules();
  @State selectedSchedule: ScheduleOption = CloudClinicStore.defaultSchedule();
  @State queue: QueueSnapshot = CloudClinicStore.queueSnapshot();

  private selectSchedule(option: ScheduleOption): void {
    this.schedules = this.schedules.map((item: ScheduleOption): ScheduleOption => {
      return {
        scheduleId: item.scheduleId,
        department: item.department,
        doctorName: item.doctorName,
        doctorTitle: item.doctorTitle,
        scheduleTime: item.scheduleTime,
        remainCount: item.remainCount,
        feeAmount: item.feeAmount,
        matchReason: item.matchReason,
        selected: item.scheduleId === option.scheduleId
      };
    });
    this.selectedSchedule = {
      scheduleId: option.scheduleId,
      department: option.department,
      doctorName: option.doctorName,
      doctorTitle: option.doctorTitle,
      scheduleTime: option.scheduleTime,
      remainCount: option.remainCount,
      feeAmount: option.feeAmount,
      matchReason: option.matchReason,
      selected: true
    };
    this.registration = {
      registrationId: this.registration.registrationId,
      department: option.department,
      doctorName: option.doctorName,
      scheduleTime: option.scheduleTime,
      registrationNo: this.registration.registrationNo,
      feeAmount: option.feeAmount,
      queueAheadCount: this.registration.queueAheadCount,
      status: 'SCHEDULE_SELECTED'
    };
  }

  build() {
    Navigation() {
      Scroll() {
        Column({ space: 16 }) {
          this.Hero()
          this.QuickActions()
          this.TriageSummary()
          this.ScheduleSelector()
          this.RegistrationSnapshot()
          this.RegistrationOverview()
          this.CardEntry()
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: 18, bottom: 28 })
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F4F8F7')
    }
    .title('患者挂号工作台')
    .mode(NavigationMode.Stack)
  }

  @Builder
  Hero() {
    Column({ space: 18 }) {
      Row() {
        Column({ space: 6 }) {
          Text(`您好，${this.patient.realName}`)
            .fontSize(30)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text('患者挂号模块 · HarmonyOS')
            .fontSize(14)
            .fontColor('#D7F7F1')
        }
        .alignItems(HorizontalAlign.Start)
        .layoutWeight(1)

        Column({ space: 4 }) {
          Text(this.cardSummary.queueNo)
            .fontSize(26)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text('候诊号')
            .fontSize(12)
            .fontColor('#D7F7F1')
        }
        .width(88)
        .height(70)
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .backgroundColor('#26A69A')
        .borderRadius(22)
      }
      .width('100%')

      Row({ space: 10 }) {
        this.HeroMetric('推荐时段', this.registration.scheduleTime)
        this.HeroMetric('挂号费', `${this.registration.feeAmount} 元`)
        this.HeroMetric('前方', `${this.queue.aheadCount} 位`)
      }
      .width('100%')
    }
    .width('100%')
    .padding(20)
    .backgroundColor('#102F2D')
    .borderRadius(28)
    .shadow({ radius: 18, color: '#220F2F2D', offsetY: 8 })
  }

  @Builder
  HeroMetric(label: string, value: string) {
    Column({ space: 4 }) {
      Text(label)
        .fontSize(11)
        .fontColor('#A7F3D0')
      Text(value)
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
    }
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Start)
    .padding(12)
    .backgroundColor('#1F4F4A')
    .borderRadius(16)
  }

  @Builder
  QuickActions() {
    Column({ space: 10 }) {
      Row({ space: 10 }) {
        this.ActionButton('患者登录', '#1F2937', 'pages/PatientLogin')
        this.ActionButton('挂号预问诊', '#0F766E', 'pages/TriageConsult')
      }
      .width('100%')
      Row({ space: 10 }) {
        this.ActionButton('挂号流程', '#2563EB', 'pages/VisitTimeline')
        this.ActionButton('多端适配', '#7C3AED', 'pages/MultiDevicePreview')
      }
      .width('100%')
    }
    .width('100%')
  }

  @Builder
  ActionButton(label: string, color: string, target: string) {
    Button(label)
      .layoutWeight(1)
      .height(46)
      .fontSize(15)
      .fontWeight(FontWeight.Medium)
      .fontColor('#FFFFFF')
      .backgroundColor(color)
      .borderRadius(18)
      .onClick(() => {
        router.pushUrl({ url: target });
      })
  }

  @Builder
  TriageSummary() {
    Column({ space: 12 }) {
      this.SectionHeader('挂号前分诊建议', 'AI 摘要已绑定到本次挂号')
      Text(this.triage.summary)
        .fontSize(14)
        .lineHeight(22)
        .fontColor('#475569')

      Row({ space: 10 }) {
        this.InfoPill('推荐科室', this.triage.recommendedDepartment)
        this.InfoPill('推荐医生', this.triage.recommendedDoctor)
      }
      .width('100%')
      Row({ space: 10 }) {
        this.InfoPill('风险级别', this.triage.urgencyLevel)
        this.InfoPill('知识命中', 'RAG 已命中')
      }
      .width('100%')
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  ScheduleSelector() {
    Column({ space: 12 }) {
      this.SectionHeader('推荐号源', '点击号源后同步更新挂号单')
      ForEach(this.schedules, (option: ScheduleOption) => {
        this.ScheduleCard(option)
      }, (option: ScheduleOption) => `${option.scheduleId}`)
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  ScheduleCard(option: ScheduleOption) {
    Column({ space: 9 }) {
      Row() {
        Column({ space: 4 }) {
          Text(`${option.department} · ${option.doctorName}`)
            .fontSize(17)
            .fontWeight(FontWeight.Bold)
            .fontColor('#14202B')
          Text(`${option.doctorTitle}  ${option.scheduleTime}`)
            .fontSize(12)
            .fontColor('#64748B')
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)

        Text(option.selected ? '已选择' : `${option.remainCount} 个号`)
          .fontSize(12)
          .fontColor(option.selected ? '#FFFFFF' : '#0F766E')
          .backgroundColor(option.selected ? '#0F766E' : '#E6F5F3')
          .padding({ left: 10, right: 10, top: 5, bottom: 5 })
          .borderRadius(14)
      }
      .width('100%')

      Text(option.matchReason)
        .fontSize(13)
        .lineHeight(20)
        .fontColor('#475569')

      Row() {
        Text(`挂号费 ${option.feeAmount} 元`)
          .fontSize(13)
          .fontWeight(FontWeight.Medium)
          .fontColor('#B45309')
        Blank()
        Button(option.selected ? '当前号源' : '选择号源')
          .height(34)
          .fontSize(13)
          .fontColor('#FFFFFF')
          .backgroundColor(option.selected ? '#94A3B8' : '#2563EB')
          .borderRadius(14)
          .onClick(() => {
            this.selectSchedule(option);
          })
      }
      .width('100%')
    }
    .width('100%')
    .padding(14)
    .backgroundColor(option.selected ? '#EEF9F6' : '#F8FAFC')
    .borderRadius(18)
  }

  @Builder
  RegistrationSnapshot() {
    Column({ space: 12 }) {
      this.SectionHeader('挂号单状态', this.registration.registrationNo)
      Row({ space: 10 }) {
        this.InfoPill('当前医生', `${this.registration.department} ${this.registration.doctorName}`)
        this.InfoPill('当前状态', RegistrationStatusMapper.label(this.registration.status))
      }
      .width('100%')
      Row({ space: 10 }) {
        this.InfoPill('候诊诊室', this.queue.windowName)
        this.InfoPill('预计等待', `${this.queue.estimatedWaitMinutes} 分钟`)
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
  RegistrationOverview() {
    Column({ space: 12 }) {
      this.SectionHeader('挂号流程', '预问诊、选号、提交、支付、候诊')
      ForEach(this.steps, (step: RegistrationStep) => {
        this.StepRow(step)
      }, (step: RegistrationStep) => `${step.id}`)
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  SectionHeader(title: string, desc: string) {
    Row() {
      Column({ space: 3 }) {
        Text(title)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#14202B')
        Text(desc)
          .fontSize(12)
          .fontColor('#64748B')
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      Text('挂号')
        .fontSize(11)
        .fontColor('#0F766E')
        .backgroundColor('#E6F5F3')
        .padding({ left: 10, right: 10, top: 4, bottom: 4 })
        .borderRadius(12)
    }
    .width('100%')
  }

  @Builder
  InfoPill(label: string, value: string) {
    Column({ space: 4 }) {
      Text(label)
        .fontSize(12)
        .fontColor('#64748B')
      Text(value)
        .fontSize(15)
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

  @Builder
  StepRow(step: RegistrationStep) {
    Row({ space: 12 }) {
      Column()
        .width(10)
        .height(10)
        .backgroundColor(RegistrationStatusMapper.color(step.status))
        .borderRadius(5)
      Column({ space: 4 }) {
        Text(step.title)
          .fontSize(15)
          .fontWeight(FontWeight.Medium)
          .fontColor('#14202B')
        Text(step.description)
          .fontSize(12)
          .fontColor('#64748B')
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
      Text(RegistrationStatusMapper.label(step.status))
        .fontSize(12)
        .fontColor(RegistrationStatusMapper.color(step.status))
        .backgroundColor(RegistrationStatusMapper.background(step.status))
        .padding({ left: 8, right: 8, top: 4, bottom: 4 })
        .borderRadius(12)
    }
    .width('100%')
  }

  @Builder
  CardEntry() {
    Column({ space: 10 }) {
      this.SectionHeader('挂号万能卡片 / 元服务入口', '桌面直达与状态前置')
      Text(`挂号时段：${this.cardSummary.scheduleText}，待支付挂号费 ${this.cardSummary.pendingFeeCount} 项，前方 ${this.cardSummary.queueAheadCount} 位，未读通知 ${this.cardSummary.unreadNoticeCount} 条。`)
        .fontSize(14)
        .lineHeight(22)
        .fontColor('#475569')
      Button('查看卡片设计')
        .width('100%')
        .height(42)
        .fontSize(15)
        .fontColor('#FFFFFF')
        .backgroundColor('#1F2937')
        .borderRadius(16)
        .onClick(() => {
          router.pushUrl({ url: 'pages/WidgetDesign' });
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }
}
