using System;
using System.Drawing;
using System.Windows.Forms;
using System.Linq;
using D=Direct;
class SignalView:Form {
 readonly DataGridView grid=new DataGridView();
 readonly TextBox search=new TextBox();
 readonly ComboBox filter=new ComboBox();
 readonly Timer poll=new Timer();
 public SignalView(){
  Text="HondaTrip • Все параметры   /   Время с последнего ответа";
  StartPosition=FormStartPosition.CenterParent;ClientSize=new Size(910,520);
  MinimumSize=new Size(680,370);
  Font=new Font("Segoe UI",10);
  var tools=new FlowLayoutPanel{Dock=DockStyle.Top,Height=44,Padding=new Padding(4)};
  filter.DropDownStyle=ComboBoxStyle.DropDownList;filter.Width=165;
  filter.Items.AddRange(new object[]{"Оба блока","i-SHIFT","Двигатель"});filter.SelectedIndex=0;
  search.Width=280;
  tools.Controls.Add(filter);tools.Controls.Add(new Label{Text="Поиск",Width=60,Height=26,TextAlign=ContentAlignment.MiddleCenter});tools.Controls.Add(search);
  tools.Controls.Add(new Label{Text="Фильтр не влияет на запись",Width=250,Height=26,TextAlign=ContentAlignment.MiddleCenter});
  grid.Dock=DockStyle.Fill;grid.ReadOnly=true;grid.RowHeadersVisible=false;grid.AllowUserToAddRows=false;grid.AllowUserToDeleteRows=false;
  grid.SelectionMode=DataGridViewSelectionMode.FullRowSelect;grid.MultiSelect=false;grid.BackgroundColor=Color.White;
  grid.AlternatingRowsDefaultCellStyle.BackColor=Color.AliceBlue;grid.RowTemplate.Height=27;
  grid.Columns.Add("code","Колонка CSV");grid.Columns[0].Width=175;
  grid.Columns.Add("label","Параметр HDS");grid.Columns[1].AutoSizeMode=DataGridViewAutoSizeColumnMode.Fill;
  grid.Columns.Add("measure","Значение");grid.Columns[2].Width=148;
  grid.Columns.Add("unit","Ед.");grid.Columns[3].Width=70;
  grid.Columns.Add("age","Давность");grid.Columns[4].Width=100;
  Controls.Add(grid);Controls.Add(tools);
  search.TextChanged+=delegate{Populate();};filter.SelectedIndexChanged+=delegate{Populate();};
  poll.Interval=500;poll.Tick+=delegate{UpdateValues();};FormClosed+=delegate{poll.Dispose();};
  Populate();poll.Start();
 }
 void Populate(){
  grid.Rows.Clear();
  foreach(var s in Signal.all){
   if(filter.SelectedIndex==1&&!s.key.StartsWith("TCM_")||filter.SelectedIndex==2&&!s.key.StartsWith("FI_"))continue;
   if((s.label+" "+s.key+" "+s.did).IndexOf(search.Text.Trim(),StringComparison.OrdinalIgnoreCase)<0)continue;
   int j=grid.Rows.Add(s.key,s.label,"—",s.unit,"—");
   grid.Rows[j].Cells[1].ToolTipText=s.label+"  /  "+s.did+"   "+s.info;
  }
  UpdateValues();
 }
 void UpdateValues(){
  lock(D.gate)foreach(DataGridViewRow row in grid.Rows){
   var k=(string)row.Cells[0].Value;
   string v;bool found=D.values.TryGetValue(k,out v)&&v!=""&&!D.ended;
   row.Cells[2].Value=found?v:"—";
   row.Cells[4].Value=found?((D.Now-D.received[k])/1000.0).ToString("0.0")+" с":"—";
  }
 }
}
