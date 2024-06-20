package com.wanda.epc.device;

import com.serotonin.bacnet4j.LocalDevice;
import com.serotonin.bacnet4j.RemoteDevice;
import com.serotonin.bacnet4j.exception.BACnetException;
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
import com.serotonin.bacnet4j.util.RequestUtils;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.ObjectUtils;

import javax.annotation.PostConstruct;
import java.text.DecimalFormat;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * @program: iot_dapc
 * @description: banet通讯协议
 * @author: Liurs
 * @create: 2022-10-17 17:23
 **/
@Service
public class BacnetCommunication extends BaseDevice implements DisposableBean {

    private final static Logger logger = LoggerFactory.getLogger(BacnetCommunication.class);

    @Autowired
    CommonDevice commonDevice;

    @Value("${bacnet.ip}")
    private String ip;

    @Value("${bacnet.port}")
    private int port;

    private Map<String, List<ObjectIdentifier>> addressMap = new HashMap<>();

    private Map<String, RemoteDevice> deviceMap = new HashMap<>();

    private LocalDevice device;

    public ThreadPoolExecutor executor = new ThreadPoolExecutor(10, 20, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), new CustomThreadFactory("iot-threadPool"));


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

    @Value("${equipmentFiltration: }")
    private String equipmentFiltration;


    @PostConstruct
    public void init() {
        try {
            //创建网络对象
            IpNetwork network = new IpNetworkBuilder()
                    .withLocalBindAddress(ip)
                    .withSubnet(subnetAddress, networkPrefixLength)
                    .withPort(port)
                    .withReuseAddress(true)
                    .build();
            DefaultTransport transport = new DefaultTransport(network);
            device = new LocalDevice(new Random().nextInt(10000), transport);
            device.initialize();
            device.startRemoteDeviceDiscovery();
            logger.info("设备初始化成功");
            loadAddressList();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public boolean processData() {
        if (!addressMap.isEmpty()) {
            for (String deviceId : addressMap.keySet()) {
                //过滤一直连接不上的设备，提升读取速度
                if (equipmentFiltration.contains(deviceId)) {
                    logger.warn("设备【{}】一直连接不上，过滤掉", deviceId);
                    continue;
                }
                RemoteDevice remoteDevice = null;
                List<ObjectIdentifier> objectIdentifiers = null;
                try {
                    if (ObjectUtils.isEmpty(deviceMap.get(deviceId))) {
                        RemoteDevice rd = device.getRemoteDeviceBlocking(Integer.parseInt(deviceId));
                        deviceMap.put(deviceId, rd);
                    }
                    remoteDevice = deviceMap.get(deviceId);
                    objectIdentifiers = addressMap.get(deviceId);
                } catch (BACnetException e) {
                    logger.error("设备【{}】连接异常", deviceId, e);
                }
                if (!CollectionUtils.isEmpty(objectIdentifiers) && remoteDevice != null) {
                    RemoteDevice finalRemoteDevice = remoteDevice;
                    List<ObjectIdentifier> finalObjectIdentifiers = objectIdentifiers;
                    executor.execute(() -> {
                        logger.warn("设备【{}】开始采集", deviceId);
                        StringBuilder stringBuffer = new StringBuilder();
                        stringBuffer.append("Active Threads: ").append(executor.getActiveCount()).append("\n");
                        stringBuffer.append("Queue Size: ").append(executor.getQueue().size()).append("\n");
                        stringBuffer.append("Completed Tasks: ").append(executor.getCompletedTaskCount());
                        logger.warn("线程池信息：" + stringBuffer);
                        try {
                            RequestUtils.readOidPresentValues(device, finalRemoteDevice, finalObjectIdentifiers, (progress, deviceId1, oid, pid, pin, value) -> {
                                if (StringUtils.isNotEmpty(String.valueOf(value))) {
                                    String outParam = deviceId1 + "." + ObjectType(oid.getObjectType().toString()) + "." + oid.getInstanceNumber();
                                    String handleValue = valueHandle(value.toString(), outParam);
                                    logger.info("点位=========={} ，采集value========【{}】 ", outParam, handleValue);
                                    List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(outParam);
                                    if (!CollectionUtils.isEmpty(deviceMessagesList)) {
                                        for (DeviceMessage deviceMessage : deviceMessagesList) {
                                            deviceMessage.setValue(handleValue);
                                            sendMessage(deviceMessage);
                                        }
                                    }
                                    return false;
                                }
                                return false;
                            });
                        } catch (Exception e) {
                            logger.error("读取{}设备失败", deviceId, e);
                        }
                    });
                }
            }
        } else {
            logger.error("加载到的点位全部为空");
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
            ObjectIdentifier oid = readObjectIdentifier(dataType, sn);
            RemoteDevice rd = deviceMap.get(deviceId);
            if (value.contains(".")) {
                value = value.substring(0, value.indexOf("."));
            }
            Encodable encodable = controlDataByType(dataType, Integer.valueOf(value));
            try {
                RequestUtils.writeProperty(device, rd, oid, PropertyIdentifier.presentValue, encodable, priority);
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
                String[] key = outParamId.split("\\.");
                if (key.length == 3) {
                    String deviceId = key[0];
                    String dataType = key[1];
                    Integer sn = Integer.valueOf(key[2]);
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
                        logger.info("【{}】点位数据类型不符合规范，请检查绑点!", outParamId);
                    }
                } else {
                    logger.info("【{}】点位不符合规范，请检查绑点!", outParamId);
                }
            } catch (Exception e) {
                logger.info("【{}】点位错误，请检查绑点!", outParamId);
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
            case "Device":
                return new ObjectIdentifier(ObjectType.device, sn);
            default:
                return null;
        }
    }

    /***
     * 将inactive、active转换0和1
     * 保留两位小数
     * 错误点位处理
     * @param value
     * @return
     */
    private String valueHandle(String value, String outParam) {
        if ("inactive".equals(value)) {
            value = "0";
        } else if ("active".equals(value)) {
            value = "1";
        }
        if (value.contains("error")) {
            value = "0.0";
            logger.info("{}读取到错误点位,转换为0", outParam);
        }
        value = value.contains("error") ? "0" : value;
        //保留两位小数
        if (value.contains(".")) {
            DecimalFormat decimalFormat = new DecimalFormat("#.##");
            return decimalFormat.format(Double.parseDouble(value));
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
