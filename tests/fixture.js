/* Данные только для проверок и скриншотов. В приложение не входят. */
(function(){ var T=new Date(); function day(n){ return iso(new Date(T.getFullYear(),T.getMonth(),T.getDate()+n)); } function md(n,d){ return shift(curMonth(),n)+"-"+d; }
  var s=state.settings, t=todayISO(), m1=md(-1,"10"); s.demoGone=true;
  state=normalize({settings:s,
    cars:[{id:"v1",name:"Toyota Camry",plate:"77 AA 777",note:"в аренде"},{id:"v2",name:"Hyundai Accent",plate:"34 BC 120",note:""}],
    clients:[{id:"c1",name:"Армен Петросян",phone:"077 00 00 00",carId:"v1",due:day(7),note:"Аренда авто",debts:[{date:m1,amount:150000,note:"Аренда"},{date:t,amount:60000,note:"Аренда"}],payments:[{date:m1,amount:90000,carId:"v1"},{date:t,amount:50000,carId:"v1"}]},
      {id:"c2",name:"ООО «Транс»",phone:"",due:"",note:"",debts:[{date:m1,amount:380000,note:"Перевозка"}],payments:[{date:t,amount:380000,carId:"v2"}]},
      {id:"c3",name:"Давид К.",phone:"",due:day(-3),note:"",debts:[{date:m1,amount:45000,note:"Ремонт"}],payments:[]}],
    workers:[{id:"w1",name:"Ашот Григорян",position:"Водитель",phone:"093 00 00 00",salary:120000,hired:md(-3,"01"),active:true,fines:[{date:t,amount:5000,note:"Опоздание"}]},{id:"w2",name:"Лиана М.",position:"Менеджер",phone:"",salary:150000,hired:md(-2,"01"),active:true}],
    expenses:[{cat:"Аренда",amount:200000,date:t,note:"Офис"},{cat:"Зарплата",amount:40000,date:t,note:"Аванс — Ашот Григорян",workerId:"w1",advance:true},{cat:"Топливо",amount:18000,date:t,note:"",carId:"v1"},{cat:"Аренда",amount:60000,date:m1,note:"Офис"}]});
  view="home"; month=curMonth(); save(); render(); window.scrollTo(0,0); })()
