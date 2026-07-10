import { router } from '@kit.ArkUI';
import { ApiRequestDescriptor, CloudClinicApi } from '../service/CloudClinicApi';

@Entry
@Component
struct PatientLogin {
  @State phone: string = '13924644424';
  @State password: string = 'password';
  @State loginHint: string = '使用 MedicalHealth 患者入口进入挂号模块';
  @State endpoint: ApiRequestDescriptor = CloudClinicApi.patientLogin();

  private submitLogin(): void {
    if (this.phone.trim().length === 0 || this.password.trim().length === 0) {
      this.loginHint = '请填写手机号和密码';
      return;
    }
    this.loginHint = '登录请求映射到 /api/patient/login，成功后进入患者挂号工作台';
    router.pushUrl({ url: 'pages/Index' });
  }

  build() {
    Navigation() {
      Column({ space: 18 }) {
        this.Header()
        this.LoginForm()
        this.EndpointPanel()
      }
      .width('100%')
      .height('100%')
      .padding({ left: 18, right: 18, top: 24, bottom: 24 })
      .backgroundColor('#F6FAFA')
    }
    .title('患者登录')
    .mode(NavigationMode.Stack)
  }

  @Builder
  Header() {
    Column({ space: 8 }) {
      Text('智慧云脑诊疗')
        .fontSize(30)
        .fontWeight(FontWeight.Bold)
        .fontColor('#14202B')
        Text('HarmonyOS 患者挂号入口')
        .fontSize(15)
        .fontColor('#64748B')
    }
    .width('100%')
    .alignItems(HorizontalAlign.Start)
  }

  @Builder
  LoginForm() {
    Column({ space: 14 }) {
      Text('账号登录')
        .fontSize(21)
        .fontWeight(FontWeight.Bold)
        .fontColor('#14202B')
      TextInput({ placeholder: '手机号', text: this.phone })
        .height(48)
        .fontSize(15)
        .backgroundColor('#F8FAFC')
        .borderRadius(14)
        .onChange((value: string) => {
          this.phone = value;
        })
      TextInput({ placeholder: '密码', text: this.password })
        .height(48)
        .fontSize(15)
        .backgroundColor('#F8FAFC')
        .borderRadius(14)
        .type(InputType.Password)
        .onChange((value: string) => {
          this.password = value;
        })
      Text(this.loginHint)
        .fontSize(13)
        .lineHeight(20)
        .fontColor('#64748B')
      Button('进入挂号工作台')
        .width('100%')
        .height(46)
        .fontSize(16)
        .fontColor('#FFFFFF')
        .backgroundColor('#0F766E')
        .borderRadius(16)
        .onClick(() => {
          this.submitLogin();
        })
    }
    .width('100%')
    .padding(18)
    .backgroundColor('#FFFFFF')
    .borderRadius(18)
    .shadow({ radius: 12, color: '#10000000', offsetY: 4 })
  }

  @Builder
  EndpointPanel() {
    Column({ space: 8 }) {
      Text('接口映射')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#14202B')
      Text(`${this.endpoint.method} ${this.endpoint.path}`)
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .fontColor('#0F766E')
      Text(`部署前端：${this.endpoint.baseUrl}`)
        .fontSize(13)
        .fontColor('#64748B')
      Text('挂号模块继续复用 MedicalHealth 的 JWT 与患者角色权限体系')
        .fontSize(13)
        .fontColor('#64748B')
    }
    .width('100%')
    .padding(16)
    .backgroundColor('#FFFFFF')
    .borderRadius(18)
  }
}
