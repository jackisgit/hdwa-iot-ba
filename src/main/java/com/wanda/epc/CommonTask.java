package com.wanda.epc;

import com.wanda.epc.device.BacnetCommunication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * @program: iot_epc
 * @description: ba采集
 * @author: liuruishuo
 * @create: 2023-10-23 09:18
 **/
@Configuration
@EnableScheduling
public class CommonTask {

    @Autowired
    private BacnetCommunication device;

    @Scheduled(cron = "0/30 * * * * ?")
    public boolean process() throws Exception {
        device.processData();
        return true;
    }

}
