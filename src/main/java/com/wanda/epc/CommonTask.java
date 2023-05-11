package com.wanda.epc;

import com.wanda.epc.device.OpcUaCommunication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: ba采集
 * @author: liuruishuo
 * @create: 2022-11-08 17:07
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private OpcUaCommunication device;// opc

    @Scheduled(cron = "0 */1 * * * ?")
    public Boolean syncRedis() throws Exception {
        device.syncRedis();
        return true;
    }

}
