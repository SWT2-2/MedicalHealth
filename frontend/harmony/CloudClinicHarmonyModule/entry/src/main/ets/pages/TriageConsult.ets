import { router } from '@kit.ArkUI';
import { ScheduleOption, TriageResult } from '../common/CloudClinicModel';
import { CloudClinicStore } from '../common/CloudClinicStore';
import { ApiRequestDescriptor, CloudClinicApi, TriageConsultRequest } from '../service/CloudClinicApi';

@Entry
@Component
struct TriageConsult {
  @State chiefComplaint: string = '咳嗽、咽痛、低热两天，夜间症状加重';
  @State symptomDuration: string = '2 天';
  @State historyText: string = '无明确药物过敏史，近期接触感冒患者';
  @State expectation: string = '希望在挂号前推荐合适科室、医生和可用号源';
  @State completenessScore: number = 86;
  @State result: TriageResult = CloudClinicStore.triageResult();
  @State schedules: ScheduleOption[] = CloudClinicStore.recommendedSchedules();
  @State endpoint: ApiRequestDescriptor = CloudClinicApi.triageConsult({
    chiefComplaint: '咳嗽、咽痛、低热两天，夜间症状加重',
    symptomDuration: '2 天',
    historyText: '无明确药物过敏史，近期接触感冒患者',
    expectation: '希望在挂号前推荐合适科室、医生和可用号源'
  });

  private submitTriage(): void {
    const request: TriageConsultRequest = {
      chiefComplaint: this.chiefComplaint,
      symptomDuration: this.symptomDuration,
      historyText: this.historyText,
      expectation: this.expectation
    };
    this.endpoint = CloudClinicApi.triageConsult(request);
    this.completenessScore = request.historyText.trim().length > 0 ? 96 : 72;
    this.result = {
      sessionId: this.result.sessionId + 1,
      chiefComplaint: request.chiefComplaint,
      recommendedDepartment: '呼吸内科',
      recommendedDoctor: '李医生',
      urgencyLevel: '普通门诊',
      summary: '系统根据症状持续时间、主诉和病史生成挂号前摘要，并把推荐科室、医生和号源衔接到挂号流程。',
      ragHitSummary: '命中呼吸道感染、发热分诊和咽痛注意事项相关知识片段。',
      aiCallStatus: 'COMPLETED'
    };
  }

  build() {
    Navigation() {
      Scroll() {
        Column({ space: 16 }) {
          this.Header()
          this.FormPanel()
          this.ResultPanel()
          this.SchedulePreview()
          this.EndpointPanel()
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: 18, bottom: 28 })
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F4F8F7')
    }
    .title('挂号前预问诊')
    .mode(NavigationMode.Stack)
  }

  @Builder
  Header() {
    Column({ space: 12 }) {
      Row() {
        Column({ space: 6 }) {
          Text('AI 挂号前置')
            .fontSize(26)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text('症状采集 · 分诊摘要 · 号源推荐')
            .fontSize(14)
            .fontColor('#D7F7F1')
        }
        .alignItems(HorizontalAlign.Start)
        .layoutWeight(1)
        Column({ space: 2 }) {
          Text(`${this.completenessScore}`)
            .fontSize(28)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
          Text('完整度')
            .fontSize(11)
            .fontColor('#D7F7F1')
        }
        .width(76)
        .height(66)
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .backgroundColor('#26A69A')
        .borderRadius(20)
      }
      Text('鸿蒙端只收集挂号前信息和展示推荐结果，医疗判断仍由 MedicalHealth 后端与医生确认。')
        .fontSize(13)
        .lineHeight(20)
        .fontColor('#FFFFFF')
    }
    .width('100%')
    .padding(20)
    .backgroundColor('#102F2D')
    .borderRadius(28)
    .shadow({ radius: 18, color: '#220F2F2D', offsetY: 8 })
  }

  @Builder
  FormPanel() {
    Column({ space: 12 }) {
      this.SectionHeader('挂号前症状描述', '填写越完整，号源推荐越准确')
      TextArea({ placeholder: '请输入主诉、症状和就诊诉求', text: this.chiefComplaint })
        .height(104)
        .fontSize(15)
        .backgroundColor('#F8FAFC')
        .borderRadius(16)
        .onChange((value: string) => {
          this.chiefComplaint = value;
        })
      Row({ space: 10 }) {
        TextInput({ placeholder: '持续时间', text: this.symptomDuration })
          .layoutWeight(1)
          .height(46)
          .fontSize(15)
          .backgroundColor('#F8FAFC')
          .borderRadius(16)
          .onChange((value: string) => {
            this.symptomDuration = value;
          })
        TextInput({ placeholder: '挂号诉求', text: this.expectation })
          .layoutWeight(1)
          .height(46)
          .fontSize(15)
          .backgroundColor('#F8FAFC')
          .borderRadius(16)
          .onChange((value: string) => {
            this.expectation = value;
          })
      }
      .width('100%')
      TextArea({ placeholder: '既往史、过敏史或补充说明', text: this.historyText })
        .height(84)
        .fontSize(15)
        .backgroundColor('#F8FAFC')
        .borderRadius(16)
        .onChange((value: string) => {
          this.historyText = value;
        })
      Button('生成挂号建议')
        .width('100%')
        .height(46)
        .fontSize(16)
        .fontColor('#FFFFFF')
        .backgroundColor('#0F766E')
        .borderRadius(18)
        .onClick(() => {
          this.submitTriage();
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  ResultPanel() {
    Column({ space: 12 }) {
      Row() {
        this.SectionHeader('挂号建议', this.result.aiCallStatus)
        Text(this.result.urgencyLevel)
          .fontSize(12)
          .fontColor('#0F766E')
          .backgroundColor('#E6F5F3')
          .padding({ left: 10, right: 10, top: 4, bottom: 4 })
          .borderRadius(12)
      }
      .width('100%')
      Text(this.result.summary)
        .fontSize(14)
        .lineHeight(22)
        .fontColor('#475569')
      Row({ space: 10 }) {
        this.ResultMetric('推荐科室', this.result.recommendedDepartment)
        this.ResultMetric('推荐医生', this.result.recommendedDoctor)
      }
      .width('100%')
      Text(this.result.ragHitSummary)
        .fontSize(13)
        .lineHeight(20)
        .fontColor('#64748B')
        .padding(12)
        .backgroundColor('#F8FAFC')
        .borderRadius(16)
      Button('进入挂号流程')
        .width('100%')
        .height(42)
        .fontSize(15)
        .fontColor('#FFFFFF')
        .backgroundColor('#2563EB')
        .borderRadius(16)
        .onClick(() => {
          router.pushUrl({ url: 'pages/VisitTimeline' });
        })
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(22)
    .shadow({ radius: 12, color: '#0D000000', offsetY: 4 })
  }

  @Builder
  SchedulePreview() {
    Column({ space: 12 }) {
      this.SectionHeader('推荐号源预览', 'AI 分诊结果直接衔接排班服务')
      ForEach(this.schedules.slice(0, 2), (option: ScheduleOption) => {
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
          Text(`${option.feeAmount} 元`)
            .fontSize(13)
            .fontWeight(FontWeight.Medium)
            .fontColor('#B45309')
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
  EndpointPanel() {
    Column({ space: 8 }) {
      this.SectionHeader('挂号接口映射', '报告中可直接对应 MedicalHealth 网关')
      Text(`${this.endpoint.method} ${this.endpoint.path}`)
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .fontColor('#0F766E')
      Text(`部署前端：${this.endpoint.baseUrl}`)
        .fontSize(13)
        .fontColor('#64748B')
      Text(`幂等场景：${this.endpoint.idempotencyScene}`)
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
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Start)
  }

  @Builder
  ResultMetric(label: string, value: string) {
    Column({ space: 4 }) {
      Text(label)
        .fontSize(12)
        .fontColor('#64748B')
      Text(value)
        .fontSize(17)
        .fontWeight(FontWeight.Bold)
        .fontColor('#14202B')
    }
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Start)
    .padding(12)
    .backgroundColor('#F8FAFC')
    .borderRadius(16)
  }
}
