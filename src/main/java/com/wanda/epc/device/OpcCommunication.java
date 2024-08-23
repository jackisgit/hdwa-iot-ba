package com.wanda.epc.device;

import cn.hutool.json.JSONUtil;
import com.wanda.epc.config.OpcConfig;
import com.wanda.epc.param.DeviceMessage;
import com.wanda.epc.util.ConvertUtil;
import org.apache.commons.lang3.StringUtils;
import org.jinterop.dcom.common.JIException;
import org.jinterop.dcom.common.JISystem;
import org.jinterop.dcom.core.JIVariant;
import org.openscada.opc.lib.common.ConnectionInformation;
import org.openscada.opc.lib.da.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import javax.annotation.PostConstruct;
import java.text.DecimalFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * @program: iot_dapc
 * @description: opc通讯协议
 * @author: Liurs
 * @create: 2022-09-13 11:23
 **/
@Service
public class OpcCommunication extends BaseDevice implements DisposableBean {

    private final static Logger logger = LoggerFactory.getLogger(OpcCommunication.class);

    private static Server server;

    private Item[] items = null;

    private Set<String> addressList = new HashSet<>();

    private Group group;

    @Autowired
    private OpcConfig opcConfig;

    @Autowired
    CommonDevice commonDevice;

    private AutoReconnectController autos = null;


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
            } else {
                ci.setClsid(opcConfig.getClsid());
            }
            server = new Server(ci, Executors.newSingleThreadScheduledExecutor());

            JISystem.setJavaCoClassAutoCollection(false);
            JISystem.setAutoRegisteration(false);
            //用于管理server的自动连接
            this.autos = new AutoReconnectController(server);
            //添加监听机制
            this.autos.addListener(new OPCAutoReconnectListener());
            //开启连接
            this.autos.connect();
            Thread.sleep(1000);
            group = server.addGroup();
            loadAddressList();
            logger.info("[OPC采集初始化]:{} 创建Client !", ci.getHost());
            return server;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    @Override
    public boolean processData() throws Exception {
        if (this.items == null || this.items.length == 0) {
            initItem();
            if (addressList.size() <= 0) {
                logger.info("========================采集测点在OPCServer全部没有=========================");
            }
        }
        Map<Item, ItemState> read = this.group.read(true, items);
        for (Map.Entry<Item, ItemState> entry : read.entrySet()) {
            Item item = entry.getKey();
            JIVariant jiVariant = entry.getValue().getValue();
            String value = readItem(jiVariant);
            logger.info("===================" + item.getId() + "+++++++++++++++++++" + value);
            if (StringUtils.isEmpty(value)) {
                logger.info("===================" + item.getId() + "+++++++++++++++++++点位数据采集为空");
                continue;
            }
            List<DeviceMessage> deviceMessagesList = deviceParamListMap.get(item.getId());
            if (!CollectionUtils.isEmpty(deviceParamListMap)) {
                for (DeviceMessage deviceMessage : deviceMessagesList) {
                    deviceMessage.setValue(value);
                    sendMessage(deviceMessage);
                }
            }
        }
        return true;
    }

    public void manualAutoSetStatus() {
        Set<String> keys = redisUtil.scan("manualAutoSet*");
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

    /**
     * 发送心跳
     */
    public void sendHeartbeat() {
        logger.info("开始心跳检测");
        Item item = items[0];
        try {
            readItem(item);
        } catch (Exception e) {
            logger.info("opc服务器断线，执行重连操作", e);
            init();
        }
    }

    @Override
    public void sendMessage(DeviceMessage dm) {
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }


    @Override
    @Async()
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws InterruptedException, AddFailedException, JIException {
        DeviceMessage deviceMessage = controlParamMap.get(meter + "-" + funcid);
        String outParamId = deviceMessage.getOutParamId();
        Item item = group.addItem(outParamId);
        String valueFlag;
        if ("1.0".equals(value)) {
            valueFlag = "true";
        } else if ("0.0".equals(value)) {
            valueFlag = "false";
        } else {
            valueFlag = value;
        }
        if (item == null) {
            logger.error("点位{}为空，请排查点位是否存在", outParamId);
            return;
        }
        dispatchCommandWithRetry(item, valueFlag, value);
    }

    /**
     * 递归发送控制指令
     *
     * @param item
     * @param valueFlag
     * @param value
     * @throws Exception
     */
    private void repeatedlyDispatchCommand(Item item, String valueFlag, String value, int retryCount) throws InterruptedException {
        logger.info("第" + retryCount + "次下发控制指令===================" + item.getId() + "+++++++++++++++++++" + value);
        JIVariant jiVariant = new JIVariant(value);
        Integer write;
        String itemNew;
        try {
            write = item.write(jiVariant);
            Thread.sleep(3000);
            itemNew = readItem(item);
        } catch (JIException e) {
            logger.error("opc服务器断线,等待重连", e);
            return;
        }
        logger.info("控制指令执行完毕，点位{}，结果{}，期望{}-{}，控制后值{}", item.getId(), write, valueFlag, formatValueFlag(valueFlag), itemNew);
        //查询控制之后的值
        //如果控制结果不为0或者控制后的值与期望不同（证明没有控制成功），重试
        if (write != 0 || !formatValueFlag(valueFlag).equals(itemNew) && retryCount < 10) {
            retryCount++;
            Thread.sleep(3000);
            repeatedlyDispatchCommand(item, valueFlag, value, retryCount);
        }
    }


    /**
     * 使用循环而非递归发送控制指令
     *
     * @param item
     * @param valueFlag
     * @param value
     * @throws InterruptedException
     */
    private void dispatchCommandWithRetry(Item item, String valueFlag, String value) throws InterruptedException {
        int maxRetries = 10;
        int retryCount = 0;
        while (retryCount < maxRetries) {
            try {
                logger.warn("下发控制指令[尝试次数: {}/{}], 点位: {}, 值: {}",
                        retryCount + 1, maxRetries, item.getId(), value);
                JIVariant jiVariant = new JIVariant(value);
                Integer writeResult = item.write(jiVariant);
                // 等待一段时间让OPC服务器有时间处理
                Thread.sleep(3000);
                // 读取点位的新值
                String itemNewValue = readItem(item);
                logger.warn("控制指令执行完毕，点位: {}, 结果: {}, 期望: {}-{}, 控制后值: {}",
                        item.getId(), writeResult, valueFlag, formatValueFlag(valueFlag), itemNewValue);
                // 检查是否控制成功
                if (writeResult == 0 && formatValueFlag(valueFlag).equals(itemNewValue)) {
                    // 成功，退出循环
                    break;
                }
            } catch (JIException e) {
                logger.error("OPC服务器断线或处理出错, 等待重连或重试", e);
            }
            retryCount++;
        }
        if (retryCount == maxRetries) {
            logger.warn("控制指令执行达到最大重试次数，点位: {}, 期望值: {}", item.getId(), valueFlag);
        }
    }

    /**
     * 格式化控制指令的值
     *
     * @param valueFlag
     * @return
     */
    private String formatValueFlag(String valueFlag) {
        try {
            DecimalFormat decimalFormat = new DecimalFormat("#.00");
            return decimalFormat.format(Double.parseDouble(valueFlag));
        } catch (Exception e) {
            return valueFlag;
        }
    }

    @Override
    public boolean processData(String... obj) throws Exception {
        return false;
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
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI2:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI1:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    /***
     * @Description
     * @param jiVariant
     * @return
     * @throws JIException
     */
    public String readItem(JIVariant jiVariant) throws JIException {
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
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI2:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            case JIVariant.VT_UI1:
                return new DecimalFormat("0.00").format(jiVariant.getObjectAsUnsigned().getValue());
            default:
                return null;
        }
    }

    /**
     * @param itemIds
     * @return
     * @throws JIException
     * @throws AddFailedException
     * @Description String数组转换成Item数组
     */
    public Item[] addItemsByGroup(String[] itemIds) throws JIException, AddFailedException {
        Map<String, Item> itemMap = this.group.addItems(itemIds);
        int arrLength = itemMap.size();
        Item[] items = new Item[arrLength];
        int index = 0;
        for (Map.Entry<String, Item> entry : itemMap.entrySet()) {
            if (index >= arrLength) {
                break;
            }
            Item value = entry.getValue();
            items[index] = value;
            index++;
        }
        return items;
    }

    private boolean initItem() {
        if (addressList != null && addressList.size() > 0) {
            String[] itemArr = new String[addressList.size()];
            addressList.toArray(itemArr);
            try {
                items = addItemsByGroup(itemArr);
            } catch (Exception e) {
                if (e instanceof AddFailedException) {
                    AddFailedException exception = (AddFailedException) e;
                    Map<String, Integer> errors = exception.getErrors();
                    Set<String> set = errors.keySet();
                    logger.info("================================OpcServer无以下测点================================");
                    logger.info(JSONUtil.toJsonStr(set));
                    logger.info("================================OpcServer无以上测点================================");
                    addressList.removeAll(set);
                    return true;
                }
            }
        }
        return true;
    }

    /**
     * @Description 记载子系统地址到addressList
     */
    private void loadAddressList() {
        for (String outParamId : deviceParamListMap.keySet()) {
            addressList.add(outParamId);
        }
    }

    @Override
    public void destroy() {
        logger.info("关闭opc连接");
        close();
    }

    private synchronized void close() {
        if (this.autos != null) {
            this.autos.disconnect();
        }
        if (this.server != null) {
            this.server.disconnect();
        }
        if (this.group != null) {
            try {
                this.group.clear();
            } catch (JIException e) {
                e.printStackTrace();
            }
        }
        if (!CollectionUtils.isEmpty(this.addressList)) {
            this.addressList.clear();
            this.items = null;
        }
        this.autos = null;
        this.server = null;
        this.group = null;
    }

}
