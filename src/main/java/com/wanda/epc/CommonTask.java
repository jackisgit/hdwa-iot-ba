package com.wanda.epc;

import com.wanda.epc.device.OpcCommunication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
    private OpcCommunication device;

    /**
     * 是否上传手自动数据
     */
    @Value("${upLoadManualAutoSet:true}")
    private boolean upLoadManualAutoSet;

    @Scheduled(cron = "${epc.cron:0/15 * * * * ?}")
    public boolean process() throws Exception {
        device.processData();
        return true;
    }

    @Scheduled(cron = "0 */3 * * * ?")
    public boolean processManualAutoSet() {
        if (upLoadManualAutoSet) {
            device.manualAutoSetStatus();
        }
        return true;
    }


    /**
     * 发送心跳并断线重连，单线程操作防止异步多线程造成重复连接问题
     *
     * @throws Exception
     */
    @Scheduled(cron = "0 */10 * * * ?")
    public void sendHeartbeat() {
        device.sendHeartbeat();
    }

}
