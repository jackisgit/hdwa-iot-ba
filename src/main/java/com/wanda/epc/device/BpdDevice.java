package com.wanda.epc.device;

import com.digitalpetri.modbus.master.ModbusTcpMaster;
import com.digitalpetri.modbus.master.ModbusTcpMasterConfig;
import com.digitalpetri.modbus.requests.ReadCoilsRequest;
import com.digitalpetri.modbus.requests.ReadDiscreteInputsRequest;
import com.digitalpetri.modbus.requests.ReadHoldingRegistersRequest;
import com.digitalpetri.modbus.requests.ReadInputRegistersRequest;
import com.digitalpetri.modbus.responses.ReadCoilsResponse;
import com.digitalpetri.modbus.responses.ReadDiscreteInputsResponse;
import com.digitalpetri.modbus.responses.ReadHoldingRegistersResponse;
import com.digitalpetri.modbus.responses.ReadInputRegistersResponse;
import com.wanda.epc.param.DeviceMessage;
import io.netty.buffer.ByteBuf;
import io.netty.util.ReferenceCountUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class BpdDevice extends BaseDevice {

    @Autowired
    private CommonDevice commonDevice;

    /**
     * ModbusIp
     */
    @Value("${modbus.serverIP}")
    private String serverIp;

    /**
     * ModbusPort
     */
    @Value("${modbus.port}")
    private Integer port;

    private static ModbusTcpMaster master;

    private static Object result = null;
    /***
     * 设备号
     */
    @Value("${modbus.unitId:1}")
    private int unitId;


    @PostConstruct
    public void init() {
        ModbusTcpMasterConfig config = new ModbusTcpMasterConfig.
                Builder(serverIp).
                setPort(port).
                build();
        master = new ModbusTcpMaster(config);
    }

    @Override
    public void sendMessage(DeviceMessage dm) {
        //如果数据变化则，发送emqx
        if (dm != null) {
            commonDevice.sendMessage(dm);
        }
    }

    /***
     * 浮点绑点：3_1
     * 3功能码
     * 1地址
     * @return
     */
    @Override
    public boolean processData() {
        for (Map.Entry<String, List<DeviceMessage>> entry : deviceParamListMap.entrySet()) {
            String outParam = entry.getKey();
            List<DeviceMessage> deviceMessageList = entry.getValue();
            try {
                String[] split = outParam.split("_");
                if (split.length == 2){
                    Integer registerTypeId = Integer.valueOf(split[0]);
                    Integer address = Integer.valueOf(split[1]);
                    String value = String.valueOf(readDevInfo(registerTypeId, 4, address, unitId, 2));
                    for (DeviceMessage deviceMessage : deviceMessageList) {
                        deviceMessage.setValue(value);
                        sendMessage(deviceMessage);
                    }
                    log.info("采集到{}的值为: {}", outParam, value);
                }
            } catch (Exception e) {
                log.error("采集{}号地址数据失败: {}", outParam, e.getMessage());
            }
        }
        return false;
    }

    @Override
    public void dispatchCommand(String meter, Integer funcid, String value, String message) throws Exception {
    }

    @Override
    public boolean processData(String... obj) throws Exception {
        return false;
    }


    /**
     * @Param registerTypeId 寄存器类型
     * @Param dataTypeId 数据类型
     * @Param address 寄存器地址
     * @Param unitId 设备号
     * @Param quantity 寄存器个数
     */
    public static Object readDevInfo(int registerTypeId, int dataTypeId, int address, int unitId, int quantity) throws Exception {
        address = Math.max(0, address) -1;
        if (registerTypeId == 1) {// 读写线圈
            CompletableFuture<ReadCoilsResponse> future = master
                    .sendRequest(new ReadCoilsRequest(address, Math.max(1, quantity)), unitId);
            ReadCoilsResponse readCoilsResponse = future.get();// 工具类做的同步返回.实际使用推荐结合业务进行异步处理
            if (readCoilsResponse != null) {
                ByteBuf buf = readCoilsResponse.getCoilStatus();
                result = buf.readBoolean();
                // number或boolean
                if (result instanceof Boolean) {
                    if ((boolean) result) {
                        result = 1;
                    } else {
                        result = 0;
                    }
                }
                ReferenceCountUtil.release(readCoilsResponse);
            }
        } else if (registerTypeId == 2) {// 读输入点开关量
            CompletableFuture<ReadDiscreteInputsResponse> future = master
                    .sendRequest(new ReadDiscreteInputsRequest(address, Math.max(1, quantity)), unitId);
            ReadDiscreteInputsResponse discreteInputsResponse = future.get();// 工具类做的同步返回.实际使用推荐结合业务进行异步处理
            if (discreteInputsResponse != null) {
                ByteBuf buf = discreteInputsResponse.getInputStatus();
                // number或boolean
                if (result instanceof Boolean) {
                    if ((boolean) result) {
                        result = 1;
                    } else {
                        result = 0;
                    }
                }
                ReferenceCountUtil.release(discreteInputsResponse);
            }
        } else if (registerTypeId == 3) {// 读写寄存器(HOLDING REGISTER)
            log.info("读写寄存器读取数据入参为【address：{}；quantity：{}；unitId：{}】", address, quantity, unitId);
            CompletableFuture<ReadHoldingRegistersResponse> future = master
                    .sendRequest(new ReadHoldingRegistersRequest(address, Math.max(1, quantity)), unitId);
            ReadHoldingRegistersResponse readHoldingRegistersResponse = future.get();// 工具类做的同步返回.实际使用推荐结合业务进行异步处理
            if (readHoldingRegistersResponse != null) {
                ByteBuf buf = readHoldingRegistersResponse.getRegisters();
                result = readDataByType(buf, dataTypeId);
                ReferenceCountUtil.release(readHoldingRegistersResponse);
            }
        } else if (registerTypeId == 4) {// 只读寄存器
            CompletableFuture<ReadInputRegistersResponse> future = master
                    .sendRequest(new ReadInputRegistersRequest(address, Math.max(1, quantity)), unitId);
            ReadInputRegistersResponse readInputRegistersResponse = future.get();// 工具类做的同步返回.实际使用推荐结合业务进行异步处理
            if (readInputRegistersResponse != null) {
                ByteBuf buf = readInputRegistersResponse.getRegisters();
                result = readDataByType(buf, dataTypeId);
                ReferenceCountUtil.release(readInputRegistersResponse);
            }
        }
        return result;
    }

    private static Object readDataByType(ByteBuf buf, int type) {
        switch (type) {
            case 1: // 二进制
                return ByteUtil.intToBinary(buf.readUnsignedShort());
            case 2: // 整形
                return buf.readShort();
            case 6: // float
                return buf.readShort();
            case 4: // 浮点
                return buf.readFloat();
            case 5:
                byte[] datasSwapped = new byte[4];
                buf.readBytes(datasSwapped);
                return ByteUtil.byte2floatSwapped(datasSwapped);
            case 3: // 十六进制
                byte[] bytes = new byte[buf.capacity()];
                buf.readBytes(bytes, 0, buf.capacity());
                return ByteUtil.byteArrToHexString(bytes, true);
            default:
                byte[] datas1 = new byte[buf.readableBytes()];
                buf.readBytes(datas1);
                return ByteUtil.byteArrToHexString(datas1);
        }
    }


}
