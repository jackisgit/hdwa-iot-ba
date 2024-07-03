1、采集器版本号：“opc_Delta_型号_V1.0"   
2、子系统：BA  
3、厂商：Delta    
4、型号：  
5、协议类型：OPC  
6、开发人：刘瑞硕(liuruishuo)  
7、开发时间：2023-03-29  
8、特殊配置说明 ：无 
  

<P>遂宁射洪 定制800毫秒延迟-不使用多线程<P>
@Async
<P>OpcUaCommunication ----208 line <P>
try {
logger.info("间隔800毫秒");
Thread.sleep(800);
} catch (Exception e) {
logger.error("线程休眠异常", e);
}