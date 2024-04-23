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

    public static int flag = 0;

    @Autowired
    private BacnetCommunication device;

    @Scheduled(cron = "0/20 * * * * ?")
    public void process() {
        if (flag == 1) {
            return;
        }
        device.processData();
    }


    /**
     * 设备掉线，定时初始化
     * @return
     */
    @Scheduled(cron = "0 0 0/8 * * ?")
    public void init() {
        System.gc();
        device.startUp();
    }

}
