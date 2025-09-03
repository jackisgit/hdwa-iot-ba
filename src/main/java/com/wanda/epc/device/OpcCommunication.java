package com.wanda.epc.device;

import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import lombok.extern.slf4j.Slf4j;
import org.jinterop.dcom.common.JIException;
import org.openscada.opc.lib.da.AddFailedException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.Set;

@Service
@Slf4j
public class OpcCommunication extends BaseDevice implements DisposableBean {


    @Autowired
    CommonDevice commonDevice;

    @Autowired
    SOAPClientDevice soapClientDevice;

    @Override
    public boolean processData() throws Exception {

        soapClientDevice.init();
        return true;

    }

    public void manualAutoSetStatus() {
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        log.info("全量同步{}个设备手自动状态", keys.size());
        if (!CollectionUtils.isEmpty(keys)) {
            for (String key : keys) {
                String manualAutoSetValue = String.valueOf(redisUtil.get(key));
                String[] split = key.split("-");
                DeviceMessage deviceMessage = new DeviceMessage();
                deviceMessage.setValue(manualAutoSetValue);
                deviceMessage.setEqId(split[0]);
                deviceMessage.setParamId(Integer.valueOf(split[1]));
                deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                commonDevice.sendAllMessage(deviceMessage);
            }
        }
    }


    @Override
    public void sendMessage(DeviceMessage dm) {
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }


    @Override
    @Async
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws JIException, AddFailedException {
        commonDevice.feedback(message);
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        String outParamId = deviceMessage.getOutParamId();

        try {
            log.info("控制指令===================" + outParamId + "===================控制值：" + value + "===================控制结果：");
        } catch (Exception e) {
            log.info("控制失败+++++++++++++++++" + outParamId + "++++++++++控制值：" + value);
        }
    }

    @Override
    public boolean processData(String... obj) throws Exception {
        return false;
    }

    @Override
    public void destroy() {
    }
}
