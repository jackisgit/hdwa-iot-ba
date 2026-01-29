package com.wanda.epc.device;

import com.serotonin.bacnet4j.LocalDevice;
import com.serotonin.bacnet4j.RemoteDevice;
import com.serotonin.bacnet4j.event.DeviceEventAdapter;
import com.serotonin.bacnet4j.npdu.ip.IpNetwork;
import com.serotonin.bacnet4j.npdu.ip.IpNetworkBuilder;
import com.serotonin.bacnet4j.service.unconfirmed.WhoIsRequest;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.PostConstruct;
import java.text.DecimalFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @program: iot_dapc
 * @description: banet通讯协议
 * @author: Liurs
 * @create: 2022-10-17 17:23
 **/
@Service
@EnableScheduling
public class BacnetCommunication extends BaseDevice implements DisposableBean {

    private final static Logger logger = LoggerFactory.getLogger(BacnetCommunication.class);

    @Autowired
    CommonDevice commonDevice;

    @Value("${bacnet.ip}")
    private String ip;

    @Value("${bacnet.port}")
    private int port;

    private Map<String, List<ObjectIdentifier>> addressMap = new ConcurrentHashMap<>();

    private Map<String, RemoteDevice> deviceMap = new ConcurrentHashMap<>();

    private LocalDevice device;

    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(4, 8, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(200), new ThreadPoolExecutor.CallerRunsPolicy());

    // BACnet 通信必须单线程
    private final ExecutorService bacnetExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r);
        t.setName("bacnet-io-thread");
        t.setDaemon(true);
        return t;
    });

    // 采集互斥锁，防止重入堆积
    private final AtomicBoolean collecting = new AtomicBoolean(false);

    /**
     * 设备连续超时计数
     */
    private final ConcurrentHashMap<String, AtomicInteger> timeoutCounter = new ConcurrentHashMap<>();

    /**
     * 被临时拉黑的设备（key=deviceId，value=拉黑到期时间戳）
     */
    private final ConcurrentHashMap<String, Long> blacklist = new ConcurrentHashMap<>();

    // 连续超时阈值
    private static final int TIMEOUT_THRESHOLD = 3;

    // 拉黑时长（毫秒），这里是 10 分钟
    private static final long BLACKLIST_DURATION_MS = 10 * 60 * 1000L;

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
            // 1. 创建 IP 网络（这里设置超时）
            IpNetwork network = new IpNetworkBuilder().withLocalBindAddress(ip).withSubnet(subnetAddress, networkPrefixLength).withPort(port).withReuseAddress(true).build();

            // 2. 创建 Transport（你这个版本一般只有这个构造）
            DefaultTransport transport = new DefaultTransport(network);

            // 3. 创建 LocalDevice
            device = new LocalDevice(10001, transport);
            device.initialize();

            // 4. 监听 I-Am
            device.getEventHandler().addListener(new DeviceEventAdapter() {
                @Override
                public void iAmReceived(RemoteDevice rd) {
                    deviceMap.put(String.valueOf(rd.getInstanceNumber()), rd);
                    logger.info("发现BACnet设备 instanceId={}", rd.getInstanceNumber());
                }
            });

            // 5. 发送 Who-Is
            device.sendGlobalBroadcast(new WhoIsRequest());

            logger.info("BACnet 设备初始化成功");
            loadAddressList();

            // 延迟 10 秒补发 Who-Is（解决设备启动慢、网络未就绪）
            Executors.newSingleThreadScheduledExecutor().schedule(() -> {
                try {
                    device.sendGlobalBroadcast(new WhoIsRequest());
                    logger.info("延迟补发 Who-Is");
                } catch (Exception e) {
                    logger.warn("延迟 Who-Is 失败", e);
                }
            }, 10, TimeUnit.SECONDS);

        } catch (Exception e) {
            logger.error("BACnet 初始化失败", e);
        }
    }

    private RemoteDevice getOrDiscoverDevice(String deviceId) {
        RemoteDevice rd = deviceMap.get(deviceId);
        if (rd != null) {
            return rd;
        }

        try {
            rd = device.getRemoteDeviceBlocking(Integer.parseInt(deviceId));
            deviceMap.put(deviceId, rd);
            logger.info("主动发现设备 instanceId={}", deviceId);
            return rd;
        } catch (Exception e) {
            logger.warn("主动发现设备 {} 失败", deviceId);
            return null;
        }
    }

    @Scheduled(fixedDelay = 5 * 60 * 1000)
    public void rediscover() {
        device.sendGlobalBroadcast(new WhoIsRequest());
    }

    @Override
    public boolean processData() {
        if (!collecting.compareAndSet(false, true)) {
            logger.warn("BACnet 正在采集中，跳过本轮调度");
            return true;
        }

        try {
            doCollect();
        } finally {
            collecting.set(false);
        }
        return true;
    }

    private void doCollect() {
        if (addressMap.isEmpty()) {
            logger.error("加载到的点位全部为空");
            return;
        }

        for (String deviceId : addressMap.keySet()) {
            String[] devs = equipmentFiltration.split(",");
            if (devs.length > 0 && Arrays.asList(devs).contains(deviceId)) {
                logger.warn("已配置设备【{}】过滤", deviceId);
                continue;
            }

            Long blackUntil = blacklist.get(deviceId);
            if (blackUntil != null) {
                if (System.currentTimeMillis() < blackUntil) {
                    logger.warn("设备【{}】处于拉黑期，跳过采集", deviceId);
                    continue;
                } else {
                    // 拉黑到期，解除
                    blacklist.remove(deviceId);
                    timeoutCounter.remove(deviceId);
                    logger.info("设备【{}】拉黑期结束，恢复采集", deviceId);
                }
            }

            RemoteDevice remoteDevice = getOrDiscoverDevice(deviceId);
            if (remoteDevice == null) {
                logger.warn("设备【{}】当前不可达，跳过采集", deviceId);
                continue;
            }

            List<ObjectIdentifier> objectIdentifiers = addressMap.get(deviceId);
            if (CollectionUtils.isEmpty(objectIdentifiers)) {
                continue;
            }

            bacnetExecutor.execute(() -> collectOneDevice(deviceId, remoteDevice, objectIdentifiers));
        }
    }

    private void collectOneDevice(String deviceId, RemoteDevice remoteDevice, List<ObjectIdentifier> oids) {
        logger.warn("设备【{}】开始采集", deviceId);

        try {
            int batchSize = 10;
            List<List<ObjectIdentifier>> batches = new ArrayList<>();
            for (int i = 0; i < oids.size(); i += batchSize) {
                batches.add(oids.subList(i, Math.min(i + batchSize, oids.size())));
            }

            for (List<ObjectIdentifier> batch : batches) {
                RequestUtils.readOidPresentValues(device, remoteDevice, batch, (progress, deviceId1, oid, pid, pin, value) -> {
                    if (value != null) {
                        // 成功一次就清空超时计数
                        timeoutCounter.remove(deviceId);

                        String outParam = deviceId1 + "." + ObjectType(oid.getObjectType().toString()) + "." + oid.getInstanceNumber();

                        String handleValue = convertValue(value);
                        List<DeviceMessage> list = deviceParamListMap.get(outParam);
                        if (!CollectionUtils.isEmpty(list)) {
                            for (DeviceMessage dm : list) {
                                dm.setValue(handleValue);
                                executor.execute(() -> sendMessage(dm));
                            }
                        }
                    }
                    return false;
                });
            }
        } catch (com.serotonin.bacnet4j.exception.BACnetTimeoutException e) {
            int count = timeoutCounter.computeIfAbsent(deviceId, k -> new AtomicInteger(0)).incrementAndGet();

            logger.warn("设备【{}】采集超时，第 {} 次", deviceId, count);

            if (count >= TIMEOUT_THRESHOLD) {
                long until = System.currentTimeMillis() + BLACKLIST_DURATION_MS;
                blacklist.put(deviceId, until);
                timeoutCounter.remove(deviceId);
                logger.error("设备【{}】连续 {} 次超时，拉黑 {} 分钟", deviceId, TIMEOUT_THRESHOLD, BLACKLIST_DURATION_MS / 60000);
            }
        } catch (Exception e) {
            logger.error("读取设备【{}】失败", deviceId, e);
        }
    }

    private String convertValue(Encodable value) {
        if (value instanceof Real) {
            return String.format("%.2f", ((Real) value).floatValue());
        }
        if (value instanceof Enumerated) {
            return ((Enumerated) value).intValue() == 1 ? "1" : "0";
        }
        if (value instanceof UnsignedInteger) {
            return String.valueOf(((UnsignedInteger) value).longValue());
        }
        return value.toString();
    }


    public void manualAutoSetStatus() {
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
            if (rd == null) {
                logger.warn("设备【{}】未发现，无法下发控制指令", deviceId);
                return;
            }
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
        bacnetExecutor.shutdownNow();
        executor.shutdownNow();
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
                        List<ObjectIdentifier> objectIdentifiers;
                        if (result) {
                            objectIdentifiers = addressMap.get(deviceId);
                        } else {
                            objectIdentifiers = new ArrayList<>();
                        }
                        objectIdentifiers.add(oid);
                        addressMap.put(deviceId, objectIdentifiers);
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
