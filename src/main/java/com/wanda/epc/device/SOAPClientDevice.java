package com.wanda.epc.device;//import java.io.ByteArrayOutputStream;

import cn.hutool.core.date.DateTime;
import com.wanda.epc.xunrao.org.opcfoundation.webservices.xmlda._1.*;
import com.wanda.epc.xunrao.vo.OPCData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.annotation.PostConstruct;
import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Unmarshaller;
import javax.xml.namespace.QName;
import javax.xml.soap.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;


/**
 * @author panda fang
 * @since 2015-03-15
 */
@Service
@Slf4j
public class SOAPClientDevice {

    // 其实就 webservice 的 url
//	private static final String endpoint = "http://webservice.webxml.com.cn/WebServices/WeatherWebService.asmx";

    @Value("${endpoint}")
    private String endpoint;

    @Value("${maxElementsReturned:500}")
    private String maxElementsReturned;

    @Value("${batchSize:500}")
    private Integer batchSize;

    /**
     * 是否读取全部点
     */
    @Value("${isReadPrivatePoint:false}")
    private Boolean isReadPrivatePoint;

    private static final String namespace = "http://opcfoundation.org/webservices/XMLDA/1.0/";

    private final List<OPCData> dataSource = new ArrayList<>();

    private List<String> serverSubHandleList = new ArrayList<String>();

    @PostConstruct
    public void init() {
        try {
            GetStatusResponse statusResponse = getStatus();
            String status = statusResponse.getStatus().getStatusInfo();
            log.warn("======运行状态：{}", status);
            browse("", dataSource);
            log.warn("======加载点位：{}", dataSource.size());
            dataSource.forEach(opcData -> {
                log.warn("======初始化点位：{}", opcData.getOPCName());
            });
        } catch (Exception e) {
            log.error("初始化失败: " + e);
        }
    }

    public void reconnect() {
        try {
            GetStatusResponse statusResponse = getStatus();
            String status = statusResponse.getStatus().getStatusInfo();
            if ("Running".equals(status)) {
                log.warn("======重连监测运行状态：{}", status);
            } else {
                log.warn("======运行状态异常开始重连：{}", status);
                init();
            }
        } catch (Exception e) {
            log.error("运行状态查询异常，开始重连: " + e);
            init();
        }
    }


    public List<OPCData> loadData() {
        try {
            GetStatusResponse statusResponse = getStatus();
            String status = statusResponse.getStatus().getStatusInfo();
            log.warn("======运行状态：{}", status);
            String szValue = readInLargeBatches(dataSource);
            log.warn("======读取数据" + szValue);
            log.warn("======读取数据：{}", dataSource.size());
            dataSource.forEach(opcData -> {
                log.warn("点位名称：{},点位值:{},更新时间:{}", opcData.getOPCName(), opcData.getOPCValue(), opcData.getOPCTime());
            });

            return dataSource;
        } catch (Exception e) {
            log.error("读取数据失败: " + e);
        }
        return new ArrayList<>();
    }

    public String readInLargeBatches(List<OPCData> dataSource) throws Exception {
        if (dataSource == null || dataSource.isEmpty()) {
            return "无数据需要读取";
        }
        int totalSize = dataSource.size();
        int totalBatches = (int) Math.ceil((double) totalSize / batchSize);
        log.warn("开始读取，总计 " + totalSize + " 个点，分 " + totalBatches + " 批进行");
        for (int i = 0; i < totalBatches; i++) {
            int fromIndex = i * batchSize;
            int toIndex = Math.min(fromIndex + batchSize, totalSize);
            List<OPCData> currentBatch = dataSource.subList(fromIndex, toIndex);
            log.warn("读取第 " + (i + 1) + " 批，包含 " + currentBatch.size() + " 个点");
            try {
                read(currentBatch);
            } catch (Exception e) {
                log.error("读取第 " + (i + 1) + " 批失败: " + e);
            }
        }
        return "读取完成，共 " + totalBatches + " 批";
    }


    private static String getXmlFromSOAPMessage(SOAPMessage msg) throws SOAPException, IOException {
        ByteArrayOutputStream byteArrayOS = new ByteArrayOutputStream();
        msg.writeTo(byteArrayOS);
        return byteArrayOS.toString();
    }

    public GetStatusResponse getStatus() throws SOAPException, IOException, JAXBException {
        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/GetStatus");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
//        QName bodyName =  new QName(namespace, "GetStatus LocaleID=\"en-US\" ClientRequestHandle=\"\"");
        QName bodyName = new QName(namespace, "GetStatus");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);
        bodyElement.setAttribute("LocaleID", "en-US");
        bodyElement.setAttribute("ClientRequestHandle", "");

        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        SOAPMessage response = connection.call(message, endpoint);
        connection.close();

        SOAPBody responseBody = response.getSOAPBody();
        NodeList list = responseBody.getChildNodes();
        JAXBContext jaxbContext = JAXBContext.newInstance(GetStatusResponse.class);
        Unmarshaller jaxbUnmarshaller = jaxbContext.createUnmarshaller();
        GetStatusResponse statusResponse = (GetStatusResponse) jaxbUnmarshaller.unmarshal(list.item(1));
        log.warn(statusResponse.getStatus().getStatusInfo());

        return statusResponse;
    }

    public List<OPCData> browse(String itemName, List<OPCData> opcDataList) throws
            SOAPException, IOException, JAXBException {
        if (opcDataList == null) {
            throw new NullPointerException("opcDataList can not be null");
        }
        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/Browse");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");
        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");

        QName bodyName = new QName(namespace, "Browse");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        bodyElement.setAttribute("LocaleID", "en-US");
        bodyElement.setAttribute("ClientRequestHandle", "");
        bodyElement.setAttribute("ItemName", itemName);
        bodyElement.setAttribute("MaxElementsReturned", maxElementsReturned);
        bodyElement.setAttribute("ElementNameFilter", "");
        bodyElement.setAttribute("VendorFilter", "");
        bodyElement.setAttribute("ReturnErrorText", "true");


        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        SOAPMessage response = connection.call(message, endpoint);
        connection.close();

        SOAPBody responseBody = response.getSOAPBody();
        NodeList list = responseBody.getChildNodes();
        JAXBContext jaxbContext = JAXBContext.newInstance(BrowseResponse.class);
        Unmarshaller jaxbUnmarshaller = jaxbContext.createUnmarshaller();
        BrowseResponse browseResponse = (BrowseResponse) jaxbUnmarshaller.unmarshal(list.item(1));
        List<BrowseElement> elmList = browseResponse.getElements();
        int len = elmList.size();
        BrowseElement tmpbe = null;
        for (BrowseElement browseElement : elmList) {
            tmpbe = browseElement;
            if (tmpbe != null) {
                if (tmpbe.isIsItem())        // Item
                {
                    if (isReadPrivatePoint) {
                        OPCData data = new OPCData();
                        data.setOPCName(tmpbe.getItemName());
                        opcDataList.add(data);
                    } else {
                        String szTemp = tmpbe.getItemName();
                        if (!szTemp.contains("$")) {
                            OPCData data = new OPCData();
                            data.setOPCName(tmpbe.getItemName());
                            opcDataList.add(data);
                        }
                    }

                } else        // Branch
                {
                    if (!"".equals(tmpbe.getItemName())) {
                        browse(tmpbe.getItemName(), opcDataList);
                        try {
                            Thread.sleep(5);
                        } catch (InterruptedException e) {
                            // TODO Auto-generated catch block
                            e.printStackTrace();
                        }
                    }
                }
            }


        }

       /* try {

          log.warn(getXmlFromSOAPMessage(message));
          log.warn(getXmlFromSOAPMessage(response));

        } catch (Exception e) {
            e.printStackTrace();
        }*/
        return opcDataList;
    }


    public String read(List<OPCData> opcDataList) throws SOAPException, IOException, JAXBException {
        if (opcDataList == null) {
            throw new NullPointerException("opcDataList can not be null");
        }

        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/Read");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
        QName bodyName = new QName(namespace, "Read");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        SOAPElement se = bodyElement.addChildElement("Options");
        se.setAttribute("LocaleID", "en-US");
        se.setAttribute("ClientRequestHandle", "");
        se.setAttribute("ReturnItemTime", "true");
        se.setAttribute("ReturnItemName", "true");

        se = bodyElement.addChildElement("ItemList");

        ReadRequestItemList reqItemList = new ReadRequestItemList();
        int len = opcDataList.size();
        List<ReadRequestItem> items = reqItemList.getItems();
        List<ReadRequestItem> items2 = new ArrayList<ReadRequestItem>(len);
        items.addAll(items2);

        SOAPElement itemsElem = null;
        ReadRequestItem item = null;
        for (int i = 0; i < len; i++) {
            item = new ReadRequestItem();
            items.add(i, item);
            item.setClientItemHandle(String.valueOf(i));
            item.setItemName(opcDataList.get(i).getOPCName());

            itemsElem = se.addChildElement("Items");
            itemsElem.setAttribute("ItemName", item.getItemName());
            itemsElem.setAttribute("ClientItemHandle", item.getClientItemHandle());
        }

  /*      log.warn("----- SOAP Request -----");
        log.warn(getXmlFromSOAPMessage(message));
        log.warn("------------------------");*/
        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        SOAPMessage response = connection.call(message, endpoint);
        connection.close();
        /*log.warn("----- SOAP Response -----");
        log.warn(getXmlFromSOAPMessage(response));
        log.warn("------------------------");*/


        SOAPBody responseBody = response.getSOAPBody();
        NodeList list = responseBody.getChildNodes();
        JAXBContext jaxbContext = JAXBContext.newInstance(ReadResponse.class);
        Unmarshaller jaxbUnmarshaller = jaxbContext.createUnmarshaller();
        ReadResponse readResponse = (ReadResponse) jaxbUnmarshaller.unmarshal(list.item(1));
        List<ItemValue> replyItems = readResponse.getRItemList().getItems();

        if (replyItems.size() > 0) {
            int n = 0;
            OPCData opcdata = null;
            for (ItemValue v : replyItems) {
                n = Integer.parseInt(v.getClientItemHandle());
                opcdata = opcDataList.get(n);
                opcdata.setOPCValue(v.getValue().toString());
                opcdata.setOPCTime(v.getTimestamp().toString().replace('T', ' '));
            }
        }

       /* try {
          log.warn(getXmlFromSOAPMessage(message));
          log.warn(getXmlFromSOAPMessage(response));
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }*/
        return "";
    }


    public void write(List<OPCData> opcDataList) throws SOAPException, IOException, JAXBException {
        if (opcDataList == null) {
            throw new NullPointerException("opcDataList can not be null");
        }

        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/Write");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
        QName bodyName = new QName(namespace, "Write");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        SOAPElement se = bodyElement.addChildElement("Options");
        se.setAttribute("LocaleID", "en-US");
        se.setAttribute("ClientRequestHandle", "");
        se.setAttribute("ReturnItemTime", "true");
        se.setAttribute("ReturnItemName", "true");

        se = bodyElement.addChildElement("ItemList");

        se = se.addChildElement("Items");
        se.setAttribute("ItemName", "");
        se.setAttribute("ClientItemHandle", "");

//        WriteRequestItemList reqItemList = new WriteRequestItemList();
//        int len = opcDataList.size();
//        List<ItemValue> items = reqItemList.getItems();
//        List<ReadRequestItem> items2 = new ArrayList<ReadRequestItem>(len);
//        items.addAll(items2);
//         
//        SOAPElement itemsElem = null;
//        ReadRequestItem item = null;
//        for (int i = 0; i < len; i++) {
//        	item = new ReadRequestItem();
//        	items.add(i, item);
//        	item.setClientItemHandle(String.valueOf(i)); 
//        	item.setItemName(opcDataList.get(i).getOPCName());
//        	
//        	itemsElem = se.addChildElement("Items");
//        	itemsElem.setAttribute("ItemName", item.getItemName());
//        	itemsElem.setAttribute("ClientItemHandle", item.getClientItemHandle());
//        }

        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        connection.call(message, endpoint);
        connection.close();

//        SOAPBody responseBody = response.getSOAPBody();
//        NodeList list = responseBody.getChildNodes();
//        JAXBContext jaxbContext = JAXBContext.newInstance(ReadResponse.class); 
//        Unmarshaller jaxbUnmarshaller = jaxbContext.createUnmarshaller();  
//        ReadResponse readResponse = (ReadResponse) jaxbUnmarshaller.unmarshal(list.item(1));
//        List<ItemValue> replyItems = readResponse.getRItemList().getItems();
//        
//        if (replyItems.size() > 0)
//        {
//        	int n = 0;
//        	OPCData opcdata = null;
//        	for (ItemValue v : replyItems) {
//        		n = Integer.parseInt(v.getClientItemHandle());
//        		opcdata = opcDataList.get(n);
//        		opcdata.setOPCValue(v.getValue().toString());
//        		opcdata.setOPCTime(v.getTimestamp().toString().replace('T', ' '));
//        	}
//        }
// 
//        try {
//            
////          log.warn(getXmlFromSOAPMessage(message));
////          log.warn(getXmlFromSOAPMessage(response));
//            
//        } catch (Exception e) {
//            e.printStackTrace();
//            return null;
//        }
//		return "";
    }

    public void writeItem(String itemName, String szValue) throws Exception {

        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/Write");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
        QName bodyName = new QName(namespace, "Write");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        SOAPElement se = bodyElement.addChildElement("Options");
        se.setAttribute("LocaleID", "en-US");
        se.setAttribute("ClientRequestHandle", "");
        se.setAttribute("ReturnItemTime", "false");
        se.setAttribute("ReturnItemName", "false");

        se = bodyElement.addChildElement("ItemList");
        se = se.addChildElement("Items");
        se.setAttribute("ItemName", itemName);
        se.setAttribute("ClientItemHandle", "");

        se = se.addChildElement("Value");
        se.addTextNode(szValue);

        try {
            SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
            connection.call(message, endpoint);
            connection.close();

//			log.warn(itemName + ":" + szValue);
        } catch (Exception e) {
            log.error("写入点位失败", e);
        }

    }

    public void addSubcription(List<OPCData> opcDataList) throws SOAPException, JAXBException {
        if (opcDataList == null) {
            throw new NullPointerException("opcDataList can not be null");
        }

        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/Subscribe");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
        QName bodyName = new QName(namespace, "Subscribe");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        bodyElement.setAttribute("ReturnValuesOnReply", "false");
        bodyElement.setAttribute("SubscriptionPingRate", "300");

        SOAPElement se = bodyElement.addChildElement("Options");
        se.setAttribute("LocaleID", "en-US");
        se.setAttribute("ClientRequestHandle", "");
        se.setAttribute("ReturnItemTime", "true");
        se.setAttribute("ReturnItemName", "true");

        se = bodyElement.addChildElement("ItemList");

        ReadRequestItemList reqItemList = new ReadRequestItemList();
        int len = opcDataList.size();
        List<ReadRequestItem> items = reqItemList.getItems();
        List<ReadRequestItem> items2 = new ArrayList<ReadRequestItem>(len);
        items.addAll(items2);

        SOAPElement itemsElem = null;
        for (int i = 0; i < len; i++) {
            itemsElem = se.addChildElement("Items");
            itemsElem.setAttribute("ItemName", opcDataList.get(i).getOPCName());
            itemsElem.setAttribute("ClientItemHandle", String.valueOf(i));
            itemsElem.setAttribute("EnableBuffering", "false");
        }

        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        SOAPMessage response = connection.call(message, endpoint);
        connection.close();

        SOAPBody responseBody = response.getSOAPBody();
        NodeList list = responseBody.getChildNodes();

        Node subscribeResponseNode = list.item(1);
        String serverSubHandle = subscribeResponseNode.getAttributes().getNamedItem("ServerSubHandle").getNodeValue();

        // 无法自动解析
//        JAXBContext jaxbContext = JAXBContext.newInstance(SubscribeResponse.class);
//        Unmarshaller jaxbUnmarshaller = jaxbContext.createUnmarshaller();  
//        SubscribeResponse subscribeResponse = (SubscribeResponse) jaxbUnmarshaller.unmarshal(subscribeResponseNode);  
        /////////////////


        this.serverSubHandleList.add(serverSubHandle);

//        try {
//            
//          log.warn(getXmlFromSOAPMessage(message));
//          log.warn(getXmlFromSOAPMessage(response));
//            
//        } catch (Exception e) {
//            e.printStackTrace();
//        }
        return;

    }


    public void refreshSubcription(List<OPCData> opcDataList) throws SOAPException, JAXBException {

        if (opcDataList == null) {
            throw new NullPointerException("opcDataList can not be null");
        }

        if (opcDataList.size() == 0) {
            return;
        }

        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/SubscriptionPolledRefresh");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
        QName bodyName = new QName(namespace, "SubscriptionPolledRefresh");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        DateTime dateTime = new DateTime();
        bodyElement.setAttribute("HoldTime", dateTime.toString());
        bodyElement.setAttribute("WaitTime", "5000");

        SOAPElement se = bodyElement.addChildElement("Options");
        se.setAttribute("LocaleID", "en-US");
        se.setAttribute("ClientRequestHandle", "");
        se.setAttribute("ReturnItemTime", "true");
        se.setAttribute("ReturnItemName", "true");

        int len = this.serverSubHandleList.size();

        SOAPElement serverSubHandlesElem = null;
        for (int i = 0; i < len; i++) {
            serverSubHandlesElem = bodyElement.addChildElement("ServerSubHandles");
            serverSubHandlesElem.addTextNode(this.serverSubHandleList.get(i));
        }

        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        SOAPMessage response = connection.call(message, endpoint);
        connection.close();

        SOAPBody responseBody = response.getSOAPBody();
        NodeList list = responseBody.getChildNodes();
        JAXBContext jaxbContext = JAXBContext.newInstance(SubscriptionPolledRefreshResponse.class);
        Unmarshaller jaxbUnmarshaller = jaxbContext.createUnmarshaller();
        SubscriptionPolledRefreshResponse subscribeRefreshResponse = (SubscriptionPolledRefreshResponse) jaxbUnmarshaller.unmarshal(list.item(1));

        List<SubscribePolledRefreshReplyItemList> replyItemList = subscribeRefreshResponse.getRItemList();

        SubscribePolledRefreshReplyItemList listItem = null;
        List<ItemValue> items = null;
        ItemValue item = null;
        OPCData opcdata = null;
        int replyItemListLen = replyItemList.size();
        for (int i = 0; i < replyItemListLen; i++) {
            listItem = replyItemList.get(i);
            items = listItem.getItems();
            int itemsLen = items.size();
            for (int j = 0; j < itemsLen; j++) {
                item = items.get(j);
                if (item.getValue() != null) {
                    int n = Integer.parseInt(item.getClientItemHandle());
                    opcdata = opcDataList.get(n);
                    opcdata.setOPCValue(item.getValue().toString());
                    opcdata.setOPCTime(item.getTimestamp().toString().replace('T', ' '));
                }
            }

        }

    }

    public void cancelSubcription() throws SOAPException {
        int len = this.serverSubHandleList.size();
        String serverSubHandle = null;
        for (int i = 0; i < len; i++) {
            serverSubHandle = this.serverSubHandleList.get(i);
            unsubscribe(serverSubHandle);
        }

        this.serverSubHandleList.clear();

    }

    private void unsubscribe(String serverSubHandle) throws SOAPException {
        //  创建消息对象
        // ===========================================
        SOAPMessage message = MessageFactory.newInstance().createMessage();
        SOAPHeader header = message.getSOAPHeader();
        header.detachNode();

        MimeHeaders mh = message.getMimeHeaders();
        mh.addHeader("SOAPAction", "http://opcfoundation.org/webservices/XMLDA/1.0/SubscriptionCancel");

        // 获取soap的信封
        SOAPEnvelope envelope = message.getSOAPPart().getEnvelope();
        envelope.setPrefix("soap");

        // 获取消息的body
        SOAPBody body = message.getSOAPBody();
        body.setPrefix("soap");
        QName bodyName = new QName(namespace, "SubscriptionCancel");
        SOAPBodyElement bodyElement = body.addBodyElement(bodyName);

        bodyElement.setAttribute("ServerSubHandle", serverSubHandle);
        bodyElement.setAttribute("ClientRequestHandle", "");


        SOAPConnection connection = SOAPConnectionFactory.newInstance().createConnection();
        connection.call(message, endpoint);
        connection.close();

//        try {
//            
//          log.warn(getXmlFromSOAPMessage(message));
//          log.warn(getXmlFromSOAPMessage(response));
//            
//        } catch (Exception e) {
//            e.printStackTrace();
//        }
    }

}
