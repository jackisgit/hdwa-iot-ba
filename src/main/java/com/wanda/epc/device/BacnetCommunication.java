package com.wanda.epc.device;

import com.serotonin.bacnet4j.LocalDevice;
import com.serotonin.bacnet4j.RemoteDevice;
import com.serotonin.bacnet4j.npdu.ip.IpNetwork;
import com.serotonin.bacnet4j.npdu.ip.IpNetworkBuilder;
import com.serotonin.bacnet4j.transport.DefaultTransport;
import com.serotonin.bacnet4j.type.Encodable;
import com.serotonin.bacnet4j.type.enumerated.ObjectType;
import com.serotonin.bacnet4j.type.enumerated.PropertyIdentifier;
import com.serotonin.bacnet4j.type.primitive.Enumerated;
import com.serotonin.bacnet4j.type.primitive.ObjectIdentifier;
import com.serotonin.bacnet4j.type.primitive.Real;
import com.serotonin.bacnet4j.type.primitive.UnsignedInteger;
import com.serotonin.bacnet4j.util.ReadListener;
import com.serotonin.bacnet4j.util.RequestUtils;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.ObjectUtils;

import javax.annotation.PostConstruct;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * @program: iot_dapc
 * @description: banet通讯协议
 * @author: Liurs
 * @create: 2022-10-17 17:23
 **/
@Slf4j
@Service
public class BacnetCommunication extends BaseDevice implements DisposableBean {

    private final static Logger logger = LoggerFactory.getLogger(BacnetCommunication.class);

    @Autowired
    CommonDevice commonDevice;

    @Value("${bacnet.ip}")
    private String ip;

    @Value("${bacnet.port}")
    private String port;

    @Value("${errorCount}")
    private Integer errorCount;

    @Value("${threadTime}")
    private Integer threadTime;

    private Map<String, List<ObjectIdentifier>> addressMap = new HashMap<>();

    private Map<String, Map<String, List<ObjectIdentifier>>> addressMapDevice = new HashMap<>();

    private Map<String, RemoteDevice> deviceMap = new HashMap<>();

    private ExecutorService executor = Executors.newFixedThreadPool(10);

    private Map<String, LocalDevice> registerDevice = new HashMap<>();

    /***
     * 掩码
     */
    @Value("${bacnet.subnetAddress}")
    private String subnetAddress;

    @Value("${bacnet.networkPrefixLength}")
    private int networkPrefixLength;

    /***
     * 级别
     */
    @Value("${bacnet.priority}")
    private int priority;

    private int flag = 0;
    private int count = 0;

    /**
     * 定时关机，然后服务器上任务定时开启
     *
     * @return
     */
/*    @Scheduled(cron = "0 0 0/4 * * ?")
    public void res() {
        flag = 1;
        log.info("=====定时初始化");
        System.gc();
        startUp();
        count = 0;
    }*/
    @Scheduled(cron = "0 0/3 * * * ?")
    public void res1() {
        log.warn("-----读取失败设备数量" + count);
        if (count < errorCount) {
            return;
        }
        log.warn("-----开始重新初始化：" + count);
        flag = 1;
        registerDevice.forEach((k, v) -> {
            v.terminate();
        });
        try {
            Thread.sleep(1000 * 60);
        } catch (Exception e) {
            logger.error("休眠出现异常", e);
        }
        addressMapDevice.clear();
        addressMap.clear();
        registerDevice.clear();
        deviceMap.clear();
        System.gc();
        startUp();
        flag = 0;
        count = 0;
    }


    @PostConstruct
    public void startUp() {
        String[] portList = port.split(",");
        for (String devicePort : portList) {
            this.init(ip, devicePort);
        }
        loadAddressList();
    }

    public void init(String ip, String devicePort) {
        try {
            //创建网络对象
            IpNetwork network = new IpNetworkBuilder()
                    .withLocalBindAddress(ip)
                    .withSubnet(subnetAddress, networkPrefixLength)
                    .withPort(Integer.parseInt(devicePort))
                    .withReuseAddress(true)
                    .build();
            DefaultTransport transport = new DefaultTransport(network);
            LocalDevice device = new LocalDevice(new Random().nextInt(10000), transport);
            device.initialize();
            device.startRemoteDeviceDiscovery();
            registerDevice.put(devicePort, device);
            logger.info("{}:{}设备初始化成功", ip, devicePort);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public boolean processData() {
        if (flag == 1) {
            return false;
        }
        if (!addressMap.isEmpty()) {
            for (String deviceId : addressMap.keySet()) {
                try {
                    String[] split = deviceId.split("_");
                    String port = split[0];
                    LocalDevice localDevice = registerDevice.get(port);
                    RemoteDevice remoteDevice = deviceMap.get(deviceId);
                    List<ObjectIdentifier> objectIdentifiers = addressMap.get(deviceId);
                    if (!CollectionUtils.isEmpty(objectIdentifiers)) {
                        executor.execute(new Runnable() {
                            @Override
                            public void run() {
                                if (flag == 1) {
                                    return;
                                }
                                try {
                                    RequestUtils.readOidPresentValues(localDevice, remoteDevice, objectIdentifiers, new ReadListener() {
                                        @Override
                                        public boolean progress(double progress, int deviceId,
                                                                ObjectIdentifier oid, PropertyIdentifier pid,
                                                                UnsignedInteger pin, Encodable value) {
                                            if (StringUtils.isNotEmpty(String.valueOf(value))) {
                                                String handleValue = valueHandle(value.toString());
                                                String outParam = deviceId + "." + ObjectType(oid.getObjectType().toString()) + "." + oid.getInstanceNumber();
                                                logger.info("端口{}====点位====={}，采集value=======【{}】 ", port, outParam, value.toString());
                                                List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(port + "_" + outParam);
                                                if (!CollectionUtils.isEmpty(deviceMessagesList)) {
                                                    for (DeviceMessage deviceMessage : deviceMessagesList) {
                                                        deviceMessage.setValue(handleValue);
                                                        sendMessage(deviceMessage);
                                                    }
                                                }
                                                return false;
                                            }else {
                                                String outParam = deviceId + "." + ObjectType(oid.getObjectType().toString()) + "." + oid.getInstanceNumber();
                                                logger.info("值为null：-----端口{}====点位====={}，采集value=======【{}】 ", port, outParam, value);
                                            }
                                            return false;
                                        }
                                    });
                                } catch (Exception e) {
                                    count++;
                                    logger.info("读取{}设备失败", deviceId);
                                }
                            }
                        });
                    }
                } catch (Exception e) {
                    logger.info("设备【{}】连接异常", deviceId);
                }
            }
        } else {
            logger.info("加载到的点位全部为空");
        }

        manualAutoSetStatus();
        return true;
    }


    private void manualAutoSetStatus() {
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        logger.info("全量同步{}个设备手自动状态", keys.size());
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
    public void dispatchCommand(String meter, Integer funcid, String value, String message) {
        commonDevice.feedback(message);
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        String outParamId = deviceMessage.getOutParamId();
        String[] key = outParamId.split("\\.");
        if (key.length == 3) {
            String deviceId = key[0];
            String dataType = key[1];
            Integer sn = Integer.valueOf(key[2]);
            String[] split = deviceId.split("_");
            LocalDevice localDevice = registerDevice.get(split[0]);
            ObjectIdentifier oid = readObjectIdentifier(dataType, sn);
            RemoteDevice rd = deviceMap.get(deviceId);
            if (value.contains(".")) {
                value = value.substring(0, value.indexOf("."));
            }
            Encodable encodable = controlDataByType(dataType, Integer.valueOf(value));
            try {
                RequestUtils.writeProperty(localDevice, rd, oid, PropertyIdentifier.presentValue, encodable, priority);
                logger.info("下发指令==================点位:{}==================控制值:{}==================", outParamId, value);
            } catch (Exception e) {
                logger.info("控制失败+++++++++++++++++点位:{}+++++++++++++++++控制值：{}+++++++++++++++++", outParamId, value);
            }
        }
    }

    @Override
    public boolean processData(String... obj) {
        return false;
    }

    @Override
    public void destroy() {

    }

    /***
     * 加载点位
     */
    private void loadAddressList() {
        for (String outParamId : deviceParamListMap.keySet()) {
            try {
                Thread.sleep(threadTime);
            } catch (Exception e) {
                logger.error("休眠异常");
            }
            try {
                String[] key = outParamId.split("\\.");
                if (key.length == 3) {
                    String deviceId = key[0];
                    String dataType = key[1];
                    Integer sn = Integer.valueOf(key[2]);
                    String[] split = deviceId.split("_");
                    String port = split[0];
                    String remoteDeviceId = split[1];
                    LocalDevice localDevice = registerDevice.get(port);
                    if (ObjectUtils.isEmpty(deviceMap.get(deviceId))) {
                        RemoteDevice rd = localDevice.getRemoteDeviceBlocking(Integer.parseInt(remoteDeviceId));
                        deviceMap.put(deviceId, rd);
                    }
                    ObjectIdentifier oid = readObjectIdentifier(dataType, sn);
                    if (oid != null) {
                        boolean result = this.addressMap.containsKey(deviceId);
                        if (result) {
                            List<ObjectIdentifier> objectIdentifiers = addressMap.get(deviceId);
                            objectIdentifiers.add(oid);
                            addressMap.put(deviceId, objectIdentifiers);
                        } else {
                            List<ObjectIdentifier> objectIdentifiers = new ArrayList<>();
                            objectIdentifiers.add(oid);
                            addressMap.put(deviceId, objectIdentifiers);
                        }
                    } else {
                        logger.error("【{}】点位数据类型不符合规范，请检查绑点!", outParamId);
                    }
                } else {
                    logger.error("【{}】点位不符合规范，请检查绑点!", outParamId);
                }
            } catch (Exception e) {
                logger.error("【{}】点位错误，请检查绑点!", outParamId, e);
            }

        }
        logger.info("点位加载完毕");
    }


    /***
     * 根据数据类型创建ObjectIdentifier对象
     * @param dataType
     * @param sn
     * @return
     */
    private ObjectIdentifier readObjectIdentifier(String dataType, Integer sn) {
        switch (dataType) {
            case "AnalogInput":
                return new ObjectIdentifier(ObjectType.analogInput, sn);
            case "AnalogOutput":
                return new ObjectIdentifier(ObjectType.analogOutput, sn);
            case "BinaryInput":
                return new ObjectIdentifier(ObjectType.binaryInput, sn);
            case "BinaryOutput":
                return new ObjectIdentifier(ObjectType.binaryOutput, sn);
            case "AnalogValue":
                return new ObjectIdentifier(ObjectType.analogValue, sn);
            case "BinaryValue":
                return new ObjectIdentifier(ObjectType.binaryValue, sn);
            case "MultiStateInput":
                return new ObjectIdentifier(ObjectType.multiStateInput, sn);
            case "MultiStateOutput":
                return new ObjectIdentifier(ObjectType.multiStateOutput, sn);
            case "MultiStateValue":
                return new ObjectIdentifier(ObjectType.multiStateValue, sn);
            default:
                return null;
        }
    }

    /***
     * 将inactive、active转换0和1
     * @param value
     * @return
     */
    private String valueHandle(String value) {
        if (value.equals("inactive")) {
            value = "0";
        } else if (value.equals("active")) {
            value = "1";
        }
        if (value.indexOf(".") != -1) {
            int decimalIndex = value.indexOf(".");
            int endIndex = Math.min(decimalIndex + 3, value.length());
            return value.substring(0, endIndex);
        }
        return value;
    }

    /***
     * 控制数据类型转换
     * @param dataType
     * @param value
     * @return
     */
    private Encodable controlDataByType(String dataType, Integer value) {
        switch (dataType) {
            case "AnalogInput":
                return new Real(Float.valueOf(value));
            case "AnalogOutput":
                return new Real(Float.valueOf(value));
            case "BinaryInput":
                return new Enumerated(value);
            case "BinaryOutput":
                return new Enumerated(value);
            case "AnalogValue":
                return new Real(Float.valueOf(value));
            case "BinaryValue":
                return new Enumerated(value);
            case "MultiStateInput":
                return new UnsignedInteger(value);
            case "MultiStateOutput":
                return new UnsignedInteger(value);
            case "MultiStateValue":
                return new UnsignedInteger(value);
            default:
                return new Real(Float.valueOf(value));
        }
    }

    /***
     * 将采集到的analog-input转换AnalogInput
     * @param objectType
     * @return
     */
    private String ObjectType(String objectType) {
        String[] words = objectType.split("-");
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            sb.append(Character.toUpperCase(word.charAt(0)));
            sb.append(word.substring(1));
        }
        return sb.toString();
    }

}
