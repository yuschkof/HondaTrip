const assert=require('node:assert/strict'),fs=require('node:fs');
const ref=require('../samples/him/hds-reference.json');
const {him}=require('./paths.cjs');
const {parse}=require('./usb.cjs'),{decode}=require('./decode.cjs');
for(const [id,n] of [['114551',142],['115225',42]]){
  const file=require('node:path').join(him,'iShift-20261226-'+id+'.pcap');
  const buf=fs.readFileSync(file);
  let off=24;
  while(off+16<=buf.length)off+=16+buf.readUInt32LE(off+8);
  assert.equal(off,buf.length);
  const ps=parse(file), {rows,groups,requests}=decode(ps);
  const live=rows.filter(r=>r.tcm_V&&r.command_mm), friction=rows.filter(r=>r.copy_total&&r.gap_1_mm);
  assert.equal(live.length,n);assert.equal(friction.length,n);
  const series=(row,key,gears)=>gears.split('').map(g=>row[key+'_'+g+'_mm']);
  for(const r of live){
    assert.deepEqual(series(r,'selector','123456R'),ref.selector_mm_1_to_6_R);
    assert.equal(r.selector_neutral_mm,ref.neutral_mm);
    assert.deepEqual([r.touch_short_mm,r.touch_medium_mm,r.touch_long_mm],ref.touch_mm_short_medium_long);
  }
  for(const r of friction){
    assert.deepEqual(series(r,'gap','123456R'),ref.gap_mm_1_to_6_R);
    assert.deepEqual(series(r,'sync','123456'),ref.sync_mm_1_to_6);
    for(const k of ['copy','friction'])assert.deepEqual(['1','2','3','total'].map(i=>r[k+'_'+i]),ref.friction_1_2_3_total);
  }
  if(id==='115225'){
    for(const [time,...vals] of [['07:52:36.169',664,663,13.97,-9.60,14.41,84],['07:52:51.460',673,673,14.05,-10.2,14.40,85],['07:53:00.999',668,670,14.11,-10.2,14.40,85]]){
      const r=live.find(r=>r.utc.includes(time));
      assert.deepEqual([r.engine_rpm,r.slip_rpm,r.tcm_V,r.torque_Nm,r.position_mm,r.coolant_C],vals);
      assert.deepEqual([r.command_mm,r.idle_target_rpm,r.clutch_C,r.actuator_C,r.board_C,r.intake_C],[14.37,656,65,-3,5,18]);
    }
  }else{
    for(const did of ['2480','24d0','24d1','24d2','24d3','24d5']){
      assert.equal(requests.get('22'+did),2);
      assert.equal(groups.filter(g=>g.ids.join('')===did).length,2);
    }
  }
  const dt=live.slice(1).map((r,i)=>Date.parse(r.utc)-Date.parse(live[i].utc)).sort((x,y)=>x-y);
  console.log(require('node:path').basename(file), 'OK',n,'cycles, median gap',dt[dt.length>>1],'ms, max',dt.at(-1),'ms');
}
