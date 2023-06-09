package com.wanda.epc;

import com.wanda.epc.device.OpcCommunicationAsync;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: ba异步采集
 * @author: liuruishuo
 * @create: 2022-11-08 17:07
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private OpcCommunicationAsync device;// opc

    @Scheduled(cron = "0 */3 * * * ?")
    public boolean processControlData(){
        device.manualAutoSetStatus();
        return true;
    }


    @Scheduled(cron = "0 */3 * * * ?")
    public void sendHeartbeat() {
        device.sendHeartbeat();
    }

}
