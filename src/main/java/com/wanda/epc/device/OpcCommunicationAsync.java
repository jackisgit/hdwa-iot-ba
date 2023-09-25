package com.wanda.epc.device;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.Executors;
import javax.annotation.PostConstruct;
import org.jinterop.dcom.common.JIException;
import org.jinterop.dcom.common.JISystem;
import org.jinterop.dcom.core.JIVariant;
import org.openscada.opc.lib.common.ConnectionInformation;
import org.openscada.opc.lib.da.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import com.wanda.epc.common.RedisUtil;
import com.wanda.epc.config.OpcConfig;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;

/**
 * @program: iot_dapc
 * @description: opc da通讯协议
 * @author: Liurs
 * @create: 2022-09-13 11:23
 **/
@Service
public class OpcCommunicationAsync extends BaseDevice {

    @Autowired
    RedisUtil redisUtil;

    private final static Logger logger = LoggerFactory.getLogger(OpcCommunicationAsync.class);

    private static Server server;

    @Autowired
    private OpcConfig opcConfig;

    @Autowired
    CommonDevice commonDevice;

    @Value("${updateRate}")
    private int updateRate;

    private AutoReconnectController autos = null;

    private AccessBase access;

    private Map<String, Item> opcItems = new HashMap<String, Item>();

    private Map<String, Integer> map = new HashMap<>();

    @PostConstruct
    public Server init() {
        try {
            close();
            ConnectionInformation ci = new ConnectionInformation();
            ci.setHost(opcConfig.getHost());
            ci.setDomain(opcConfig.getDomain());
            ci.setUser(opcConfig.getUser());
            ci.setPassword(opcConfig.getPassword());
            ci.setClsid(opcConfig.getClsid());
            String progId = opcConfig.getProgId();
            if (progId != null) {
                ci.setProgId(progId);
            }
            server = new Server(ci, Executors.newSingleThreadScheduledExecutor());
            server.setDefaultUpdateRate(this.updateRate);
            JISystem.setJavaCoClassAutoCollection(false);
            JISystem.setAutoRegisteration(false);
            // 用于管理server的自动连接
            this.autos = new AutoReconnectController(server);
            // 添加监听机制
            this.autos.addListener(new OPCAutoReconnectListener());
            // 开启连接
            this.autos.connect();
            logger.info("[OPC采集初始化]:{} 创建Client !", ci.getHost());
            processData();
            return server;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    @Override
    public boolean processData() throws Exception {
        access = new Async20Access(server, updateRate, true); // 500代表刷新频率 true表示初始化是否访问
        for (String itemId : deviceParamListMap.keySet()) {
            try {
                logger.info("加载：" + itemId);
                access.addItem(itemId, new DataCallback() {
                    public void changed(Item item, ItemState itemState) {
                        if (opcItems.get(item.getId()) == null)
                            opcItems.put(item.getId(), item);
                        String value = null;
                        String outParam = item.getId();
                        JIVariant jv = itemState.getValue();
                        try {
                            int i = jv.getType();
                            if (i == 2) {
                                value = String.valueOf(jv.getObjectAsShort());
                            } else if (i == 4) {
                                value = String.valueOf(new DecimalFormat("0.00").format(jv.getObjectAsFloat()));
                            } else if (i == 5) {
                                value = String.valueOf(new DecimalFormat("0.00").format(jv.getObjectAsDouble()));
                            } else if (i == 7) {
                                value = String.valueOf(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(jv.getObjectAsDate()));
                            } else if (i == 8) {
                                value = jv.getObjectAsString2();
                            } else if (i == 11) {
                                value = String.valueOf(jv.getObjectAsBoolean());
                                if (value.equals("false")) {
                                    value = "0";
                                } else {
                                    value = "1";
                                }
                            } else if (i == 3) {
                                value = String.valueOf(jv.getObjectAsInt());
                            } else if (i == 18) {
                                value = String.valueOf(jv.getObjectAsUnsigned().getValue());
                            } else if (i == 19) {
                                value = String.valueOf(jv.getObjectAsUnsigned().getValue());
                            } else if (i == 0) {
                                try {
                                    value = String.valueOf(jv.getObjectAsUnsigned().getValue());
                                    System.out.println("i == 0 value:" + value);
                                } catch (Exception e) {
                                    logger.warn("点位: {} ,没有取到值！type is {}",outParam, i);
                                }
                            }
                            if (value == null) {
//                                value = null;
                                logger.warn("点位: {} type is {} ; value is null ", outParam, i);
                            } else {
                                if (value.equals("0.00")) {
                                    value = "0";
                                } else if (value.equals("1.000")) {
                                    value = "1";
                                }
                            }
                            logger.info(new Date() + item.getId() + ":" + value);
                        } catch (JIException e) {
                            logger.error("点{}, 值={} , 转换为字符串错误",outParam , jv);
                        }
                        List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(item.getId());
                        if (!CollectionUtils.isEmpty(deviceMessagesList)) {
                            for (DeviceMessage deviceMessage : deviceMessagesList) {
                                deviceMessage.setValue(value);
                                deviceMessage.setUpdateTime(ConvertUtil.getNowDateTime("yyyyMMddHHmmss"));
                                sendMessage(deviceMessage);
                                logger.info("发送数据" + deviceMessage.getEqId() + deviceMessage.getParamId() + "值为：" + value);
                            }
                        }
                    }
                });
            } catch (Exception e) {
                logger.error("向opc增加点" + itemId + "错误:" + e.getMessage());
            }
            Thread.sleep(10);
        }
        // start reading
        access.bind();
        logger.info("休眠30s");
        Thread.sleep(30 * 1000);
        return true;
    }

    public void manualAutoSetStatus(){
        Set<String> keys = redisUtil.scan("manualAutoSet*");
        logger.info("全量同步{}个设备手自动状态", keys.size());
        if (!CollectionUtils.isEmpty(keys)){
            for (String key:keys){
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
        Item item = this.opcItems.get(outParamId);
        JIVariant jiVariant = new JIVariant(value);
        try {
            Integer write = item.write(jiVariant);
            logger.info("控制指令==================="+item.getId()+"===================控制值："+value+"===================控制结果："+write);
        }catch (Exception e){
            logger.info("控制失败+++++++++++++++++"+item.getId()+"++++++++++控制值："+value);
        }
    }


    /***
     * @Description
     * @param item 点位
     * @return
     * @throws JIException
     */
    public String readItem(Item item) throws JIException {
        JIVariant jiVariant = item.read(false).getValue();
        switch (jiVariant.getType()) {
            case JIVariant.VT_I2:
                short shortValue = jiVariant.getObjectAsShort();
                return String.valueOf(shortValue);
            case JIVariant.VT_I4:
                int intValue = jiVariant.getObjectAsInt();
                return String.valueOf(intValue);
            case JIVariant.VT_I8:
                long longValue = jiVariant.getObjectAsLong();
                return String.valueOf(longValue);
            case JIVariant.VT_R4:
                float floatValue = jiVariant.getObjectAsFloat();
                return String.valueOf(new DecimalFormat("0.00").format(floatValue));
            case JIVariant.VT_R8:
                double doubleValue = jiVariant.getObjectAsDouble();
                return String.valueOf(new DecimalFormat("0.00").format(doubleValue));
            case JIVariant.VT_BOOL:
                boolean boolValue = jiVariant.getObjectAsBoolean();
                return String.valueOf(boolValue);
            case JIVariant.VT_BSTR:
                return jiVariant.getObjectAsString2();
            case JIVariant.VT_UI4:
                return String.valueOf(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    @Override
    public boolean processData(String... obj) {
        return false;
    }

    /**
     * 发送心跳
     */
    public void sendHeartbeat() {
        try {
            Map.Entry<String, Item> entry = opcItems.entrySet().iterator().next();
            Item item = entry.getValue();
            readItem(item);
        } catch (Exception e) {
            logger.info("opc服务器断线，执行重连操作", e);
            init();
        }
    }

    private synchronized void close() throws JIException {
        if (this.autos != null) {
            this.autos.disconnect();
        }
        if (this.server != null) {
            this.server.disconnect();
        }
        if (this.access !=null){
            access.unbind();
        }
        if (this.opcItems !=null){
            opcItems.clear();
        }
        this.autos = null;
        this.server = null;
        this.opcItems = new HashMap<String, Item>();
    }
}
