//package com.wanda.epc.xunrao;
//
//import com.wanda.epc.xunrao.org.opcfoundation.webservices.xmlda._1.GetStatusResponse;
//import com.wanda.epc.xunrao.vo.OPCData;
//
//import javax.swing.*;
//import javax.swing.table.AbstractTableModel;
//import javax.swing.table.DefaultTableModel;
//import javax.swing.table.TableModel;
//import java.awt.*;
//import java.awt.event.ActionEvent;
//import java.awt.event.ActionListener;
//import java.io.*;
//import java.net.URISyntaxException;
//import java.util.ArrayList;
//import java.util.List;
//import java.util.Properties;
//
//
//public class MainFrame extends JFrame {
//
//	private static final String QUERY_FAILED = "操作失败\n常见问题：服务器未启动或连接地址错误";
//
//
//	/**
//	 *
//	 */
//	private static final long serialVersionUID = 2269971701250845501L;
//
//
//	private SOAPClient soapClient;
//
//	private JTextField textInput;
//
//	private JButton btnSaveUrl;
//	private JButton btnStatus;
//	private JButton btnBrowse;
//	private JButton btnRead;
//	private JButton btnWrite;
//	private JButton btnAddSubscription;
//	private JButton btnRefreshSubscription;
//	private JButton btnCancelSubscription;
//
//	private JTable table;
//
//	private final List<OPCData> dataSource = new ArrayList<OPCData>();
//
//	public MainFrame(String title) throws HeadlessException {
//		super(title);
//		// TODO Auto-generated constructor stub
//		this.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
//		this.setSize(800, 600);
//		addComponentToPane(this.getContentPane());
//		this.setLocationRelativeTo(null);
//		soapClient = new SOAPClient();
//
//	}
//
//
//	private void addComponentToPane(Container containerPane) {
//		// TODO Auto-generated method stub
//		JPanel panel = new JPanel();
//		panel.setLayout( new WrapLayout());
//
//		textInput = new JTextField(30);
//		panel.add(textInput);
//		try {
//			textInput.setText(readConfig());
//		} catch (URISyntaxException e1) {
//			// TODO Auto-generated catch block
//			e1.printStackTrace();
//		}
//		textInput.setToolTipText("在此输入soap web service服务地址");
//
//		btnSaveUrl = new JButton("SaveUrl");
//		panel.add(btnSaveUrl);
//		btnSaveUrl.setToolTipText("使用输入的url 并持久保存以便下次使用");
//		btnSaveUrl.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					writeConfig(textInput.getText());
//				} catch (URISyntaxException e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//				}
//			}
//		});
//
//		btnStatus = new JButton("Status");
//		panel.add(btnStatus);
//		btnStatus.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					GetStatusResponse statusResponse = soapClient.getStatus();
//					String  status = statusResponse.getStatus().getStatusInfo();
//					JOptionPane.showMessageDialog(null, status, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//
//
//
//		btnBrowse = new JButton("Browse");
//		panel.add(btnBrowse);
//		btnBrowse.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					dataSource.clear();
//					soapClient.browse("", dataSource);
//					AbstractTableModel model = (AbstractTableModel) table.getModel();
//					model.fireTableDataChanged(); // 这将导致表格刷新数据显示。
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//
//		btnRead = new JButton("Read");
//		panel.add(btnRead);
//		btnRead.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					soapClient.read(dataSource);
//					AbstractTableModel model = (AbstractTableModel) table.getModel();
//					model.fireTableDataChanged(); // 这将导致表格刷新数据显示。
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//
//
//
//		btnWrite = new JButton("Write");
//		panel.add(btnWrite);
//		btnWrite.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0){
//				// TODO Auto-generated method stub
//				try {
//					int row = table.getSelectedRow();
//					String itemName = table.getValueAt(row,0).toString();
//					String szValue = JOptionPane.showInputDialog(null,itemName,"写值到：\n",JOptionPane.PLAIN_MESSAGE);
//					soapClient.writeItem(itemName, szValue);
//					soapClient.read(dataSource);
//					AbstractTableModel model = (AbstractTableModel) table.getModel();
//					model.fireTableDataChanged(); // 这将导致表格刷新数据显示。
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
////					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//
//		btnAddSubscription = new JButton("Add Subscription");
//		panel.add(btnAddSubscription);
//		btnAddSubscription.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					soapClient.addSubcription(dataSource);
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//
//		btnRefreshSubscription = new JButton("Refresh Subscription");
//		panel.add(btnRefreshSubscription);
//		btnRefreshSubscription.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					soapClient.refreshSubcription(dataSource);
//					AbstractTableModel model = (AbstractTableModel) table.getModel();
//					model.fireTableDataChanged(); // 这将导致表格刷新数据显示。
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//
//		btnCancelSubscription = new JButton("Cancel Subscription");
//		panel.add(btnCancelSubscription);
//		btnCancelSubscription.addActionListener(new ActionListener() {
//
//			@Override
//			public void actionPerformed(ActionEvent arg0) {
//				// TODO Auto-generated method stub
//				try {
//					soapClient.cancelSubcription();
//					AbstractTableModel model = (AbstractTableModel) table.getModel();
//					model.fireTableDataChanged(); // 这将导致表格刷新数据显示。
//
//				} catch (Exception e) {
//					// TODO Auto-generated catch block
//					e.printStackTrace();
//					JOptionPane.showMessageDialog(null, QUERY_FAILED, "消息提示", JOptionPane.INFORMATION_MESSAGE);
//				}
//			}
//		});
//		containerPane.add(panel, BorderLayout.PAGE_START);
//
//		final String[] cols = {"OPCName" , "OPCValue", "OPCTime"};
//
//		TableModel tableModel = new DefaultTableModel() {
//
//			/**
//			 *
//			 */
//			private static final long serialVersionUID = 1L;
//
//			/* (non-Javadoc)
//			 * @see javax.swing.table.DefaultTableModel#getColumnName(int)
//			 */
//			@Override
//			public String getColumnName(int columnIndex) {
//				// TODO Auto-generated method stub
//				return cols[columnIndex];
//			}
//
//			@Override
//			public int getColumnCount() {
//				// TODO Auto-generated method stub
//				return cols.length;
//			}
//
//
//			@Override
//			public int getRowCount() {
//				// TODO Auto-generated method stub
//				return dataSource.size();
//			}
//
//
//			@Override
//			public Object getValueAt(int row, int col) {
//				String ret = "";
//				OPCData data = dataSource.get(row);
//				if (col == 0) {
//					ret = data.getOPCName();
//				}
//				else if (col == 1)
//				{
//					ret = data.getOPCValue();
//				}
//				else if (col == 2)
//				{
//					ret = data.getOPCTime();
//				}
//				return ret;
//			}
//
//
//		};
//
//
//		JScrollPane scrollPane = new JScrollPane();
//		table = new JTable(tableModel);
//		scrollPane.setViewportView(table);
//		containerPane.add(scrollPane, BorderLayout.CENTER);
//
//
//	}
//
//
//	private String readConfig() throws URISyntaxException
//	{
//		String url = SOAPClient.endpoint;
//		Properties prop = new Properties();
//		InputStream input = null;
//
//		try {
//			String path = this.getClass().getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
//			path = new File(path).getParent();
//			path = path + File.separator + "config.properties";
//			input = new FileInputStream(path);
//			// load a properties file
//			prop.load(input);
//			// get the property value and print it out
//			url = prop.getProperty("soap_url");
//			SOAPClient.endpoint = url;
//		} catch (IOException ex) {
//			ex.printStackTrace();
//			url = SOAPClient.endpoint;
//		} finally {
//			if (input != null) {
//				try {
//					input.close();
//				} catch (IOException e) {
//					e.printStackTrace();
//				}
//			}
//		}
//		return url;
//	}
//
//	private void writeConfig(String url) throws URISyntaxException
//	{
//
//		Properties prop = new Properties();
//		OutputStream output = null;
//
//		try {
//
//			String path = this.getClass().getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
//			path = new File(path).getParent();
//			path = path + File.separator + "config.properties";
//			output = new FileOutputStream(path);
//
//			// set the properties value
//			prop.setProperty("soap_url", url);
//			// save properties to project root folder
//			prop.store(output, null);
//
//			SOAPClient.endpoint = url;
//			JOptionPane.showMessageDialog(null, "新url保存成功，立即生效无需重启客户端", "消息提示", JOptionPane.INFORMATION_MESSAGE);
//
//		} catch (IOException io) {
//			io.printStackTrace();
//			JOptionPane.showMessageDialog(null, "修改失败", "消息提示", JOptionPane.ERROR_MESSAGE);
//
//		} finally {
//			if (output != null) {
//				try {
//					output.close();
//				} catch (IOException e) {
//					e.printStackTrace();
//				}
//			}
//
//		}
//	}
//
//
//
//
//}
