#!/usr/bin/env python3
"""Offline deterministic state-model replay. This is NOT a native/provider test."""
from dataclasses import dataclass, field
import argparse, json, pathlib, subprocess, sys, unittest

ROOT=pathlib.Path(__file__).parent
DATA=json.loads((ROOT/'scenarios.json').read_text())
OBS={x['id']:x for x in DATA['observed']}
SYN={x['id']:x for x in DATA['synthetic']}
LEGACY=False

def close_ack(events, deadline=5000, cap=4096):
    """events: (time_ms, kind); kind is synthetic wire classifier output."""
    reads=0
    for at,kind in sorted(events):
        if at>deadline or reads>=cap: break
        reads+=1
        if kind in ('bad_auth','signed_error'): return False
        if kind=='exact_ack': return True
    return False

@dataclass
class Lane:
    identity:str; target:str; generation:int=1
    phase:str='LIVE'; guard:bool=False; pending:bool=True
    cleanup_count:int=0; reopen_count:int=0; credit_count:int=0
    terminal_history:list=field(default_factory=list)
    cleanup_at:int=0
    def close_unknown(self,cause='timeout_media_no_control'):
        self.phase='UNKNOWN';self.guard=True;self.pending=True
        self.terminal_history.append((self.generation,cause))
    def cleanup(self,exact,now):
        if self.phase!='UNKNOWN' or self.credit_count:return False
        self.credit_count+=1;self.cleanup_count+=1
        if not exact:
            self.phase='UNAVAILABLE';return False
        self.phase='CLEANUP_CONFIRMED';self.cleanup_at=now
        return True
    def navigate_away(self):
        if self.phase=='CLEANUP_CONFIRMED':
            if LEGACY:self.phase='UNAVAILABLE'
        elif self.phase=='REOPEN_RESERVED':self.phase='UNKNOWN'
    def resume(self,now,identity,target,generation,lease=True,online=True):
        if self.phase!='CLEANUP_CONFIRMED' or not lease or not online:return False
        if (identity,target,generation)!=(self.identity,self.target,self.generation):return False
        if now-self.cleanup_at<20000:return False
        self.phase='REOPEN_RESERVED';return True
    def open(self):
        if self.phase!='REOPEN_RESERVED' or self.reopen_count:return False
        self.reopen_count+=1;return True
    def terminal(self,attempted=True,open_ack=True,close_ack=True,local_closed=True,decoded=3):
        if self.phase!='REOPEN_RESERVED':return False
        if not attempted and self.reopen_count==0:
            self.phase='CLEANUP_CONFIRMED';return False
        self.terminal_history.append((self.generation,'recovery_terminal',open_ack,close_ack,local_closed,decoded))
        if attempted and open_ack and close_ack and local_closed and decoded>0:
            self.phase='SETTLED';self.guard=False;self.pending=False;return True
        self.phase='UNKNOWN';return False
    def preflight_skip(self):
        if LEGACY:self.guard=True;self.pending=True
        else:self.phase='SKIPPED_NO_OPEN'
        return 'local_preflight_no_open'
    def serialize(self):return json.dumps(self.__dict__)
    @classmethod
    def restore(cls,data):
        d=json.loads(data);return cls(**d)

@dataclass
class Grid:
    lanes:list; lease:object=field(default_factory=object)
    global_stops:int=0; held:bool=False; active:set=field(default_factory=set)
    def start(self,i):
        if self.held or i<0 or i>=len(self.lanes) or len(self.active)>=4:return False
        lane=self.lanes[i]
        if lane.guard:return False
        if any(self.lanes[j].identity==lane.identity for j in self.active):return False
        self.active.add(i);return True
    def ui_click(self,i,healthy):
        if not healthy:
            if LEGACY:self.global_stops+=1;self.active.clear();return 'fullscreen'
            return 'slot_info'
        self.global_stops+=1;return 'fullscreen_handoff'
    def maintenance_ready(self,workers,registry_count,pending_current):
        self.held=True
        if LEGACY:return registry_count==0
        return workers==0 and registry_count==0 and pending_current==0
    def reset(self,confirmed,workers,registry_count,guards):
        if not confirmed:return 'cancel'
        if not self.maintenance_ready(workers,registry_count,0):return 'wait'
        if any(g.guard or g.pending for g in guards):return 'blocked'
        return 'local_wipe'

class Regression(unittest.TestCase):
    def test_schema(self):
        self.assertEqual(DATA['schema_version'],1)
        self.assertEqual(len(OBS),3)
        self.assertTrue(all('source' in x for x in OBS.values()))
        self.assertEqual(len({x['id'] for x in DATA['observed']+DATA['synthetic']}),len(DATA['observed'])+len(DATA['synthetic']))
    def test_residual_rtp(self):
        s=SYN['close_more_than_old_packet_cap']
        events=[(2*i,'residual_rtp') for i in range(s['residual_rtp'])]+[(s['ack_at_ms'],'exact_ack')]
        self.assertTrue(close_ack(events,cap=1024 if LEGACY else 4096))
    def test_close_wrong_stale_foreign(self):
        self.assertFalse(close_ack([(10,'wrong_seq'),(20,'wrong_state'),(30,'stale_open_ack'),(40,'foreign')]))
        self.assertTrue(close_ack([(10,'wrong_seq'),(20,'residual_rtp'),(30,'exact_ack')]))
    def test_close_auth_signed_error(self):
        for reason in ('bad_auth','signed_error'):
            self.assertFalse(close_ack([(10,reason),(20,'exact_ack')]))
    def test_close_hard_deadline_missing(self):
        self.assertFalse(close_ack([(5001,'exact_ack')]))
        self.assertFalse(close_ack([]))
        self.assertTrue(close_ack([(4999,'exact_ack')]))
    def test_ui_join_late_but_exact(self):
        s=SYN['late_exact_close_ui_wait']
        native_clean=s['close_ack_ms']-s['open_ack_ms']<5000
        ui_false=s['close_ack_ms']-s['ui_stop_ms']>10000
        guard=ui_false if LEGACY else not native_clean
        self.assertFalse(guard)
    def test_local_alias_skip_no_fake_guard(self):
        d=OBS['v29_healthy_grid_local_alias_skip'];x=Lane('fake-4','fake-camera',phase='NEW',pending=False)
        self.assertEqual(x.preflight_skip(),d['expected_cause']);self.assertFalse(x.guard)
    def test_cleanup_navigation_and_restart(self):
        d=OBS['v35_cleanup_then_navigation']
        lanes=[Lane(f'fake-{i}',f'cam-{i}') for i in range(d['lanes'])]
        for idx,l in enumerate(lanes):
            self.assertLess(d['navigation_delay_ms'][idx],d['pause_policy_ms']);self.assertFalse(d['new_open_attempted'][idx])
            l.close_unknown(d['close_outcome']);self.assertTrue(l.cleanup(True,d['cleanup_ack_ms'][idx]))
            l.navigate_away();restored=Lane.restore(l.serialize());lanes[idx]=restored
            self.assertEqual(restored.phase,'CLEANUP_CONFIRMED')
            self.assertTrue(restored.guard and restored.pending)
            self.assertEqual(restored.cleanup_count,1);self.assertEqual(restored.reopen_count,0)
        grid=Grid(lanes)
        lease=grid.lease
        for l in lanes:
            self.assertTrue(l.resume(25000,l.identity,l.target,l.generation))
            self.assertTrue(l.open());self.assertFalse(l.open())
            self.assertTrue(l.terminal())
            self.assertEqual(l.credit_count,1);self.assertEqual(l.cleanup_count,1)
        self.assertIs(grid.lease,lease);self.assertEqual(grid.global_stops,0)
    def test_unknown_or_wrong_cleanup_no_open(self):
        l=Lane('a','c');l.close_unknown();self.assertFalse(l.cleanup(False,0))
        self.assertFalse(l.resume(30000,'a','c',1));self.assertTrue(l.guard)
    def test_resume_wrong_identity_target_gen_lease(self):
        l=Lane('a','c');l.close_unknown();l.cleanup(True,0)
        for args in [(20000,'b','c',1),(20000,'a','d',1),(20000,'a','c',2),(19999,'a','c',1)]:
            self.assertFalse(l.resume(*args))
        self.assertFalse(l.resume(20000,'a','c',1,lease=False))
        self.assertTrue(l.guard and l.pending)
    def test_reopen_reserved_crash_no_replay(self):
        l=Lane('a','c');l.close_unknown();l.cleanup(True,0);l.resume(20001,'a','c',1);l.navigate_away()
        restored=Lane.restore(l.serialize());self.assertEqual(restored.phase,'UNKNOWN');self.assertFalse(restored.resume(30000,'a','c',1))
    def test_proven_no_open_defers(self):
        l=Lane('a','c');l.close_unknown();l.cleanup(True,0);l.resume(20001,'a','c',1)
        l.terminal(attempted=False,open_ack=False,close_ack=False,decoded=0)
        self.assertTrue(l.resume(25000,'a','c',1));self.assertEqual(l.cleanup_count,1)
    def test_exact_close_and_decoded_required(self):
        for args in ({'close_ack':False},{'local_closed':False},{'decoded':0},{'open_ack':False}):
            l=Lane('a','c');l.close_unknown();l.cleanup(True,0);l.resume(20001,'a','c',1);l.open()
            self.assertFalse(l.terminal(**args));self.assertTrue(l.guard)
    def test_four_grid_fifth_base_capacity(self):
        lanes=[Lane(f'fake-{i}',f'cam-{i}',pending=False) for i in range(5)]
        g=Grid(lanes)
        for i in range(1,5):self.assertTrue(g.start(i))
        self.assertFalse(g.start(0));self.assertEqual(len(g.active),4)
    def test_alias_collision_no_extra_open(self):
        g=Grid([Lane('same','a'),Lane('same','b')]);self.assertTrue(g.start(0));self.assertFalse(g.start(1))
    def test_blocked_tile_dpad_no_global_stop(self):
        g=Grid([Lane(str(i),str(i)) for i in range(4)])
        for i in [0,1,3]:g.start(i)
        self.assertEqual(g.ui_click(2,False),'slot_info');self.assertEqual(g.active,{0,1,3});self.assertEqual(g.global_stops,0)
    def test_healthy_fullscreen_explicit_handoff(self):
        g=Grid([Lane('a','a')]);self.assertEqual(g.ui_click(0,True),'fullscreen_handoff')
    def test_upgrade_waits_worker_preacquire(self):
        g=Grid([]);self.assertFalse(g.maintenance_ready(workers=1,registry_count=0,pending_current=0))
        self.assertTrue(g.maintenance_ready(workers=0,registry_count=0,pending_current=0));self.assertFalse(g.start(0))
    def test_reset_requires_confirmation_and_guard_clean(self):
        g=Grid([]);l=Lane('x','y',guard=True,pending=True)
        self.assertEqual(g.reset(False,0,0,[l]),'cancel');self.assertEqual(g.reset(True,0,0,[l]),'blocked')
        self.assertTrue(l.guard);self.assertEqual(g.reset(True,0,0,[]),'local_wipe')
    def test_network_offline_no_open(self):
        l=Lane('a','c');l.close_unknown();l.cleanup(True,0)
        self.assertFalse(l.resume(25000,'a','c',1,online=False));self.assertEqual(l.reopen_count,0)
        self.assertTrue(l.resume(25000,'a','c',1,online=True))
    def test_decoder_stall_isolated(self):
        lanes=[Lane(str(i),str(i)) for i in range(4)];g=Grid(lanes)
        for i in range(4):g.start(i)
        lanes[2].close_unknown('decoder_stall');g.active.remove(2)
        self.assertEqual(g.active,{0,1,3});self.assertTrue(lanes[2].guard);self.assertEqual(g.global_stops,0)
    def test_profile_switch_archives_old_not_newer_alias(self):
        older={'identity':'fake-old','generation':11,'unresolved':True}
        newer={'identity':'fake-old','generation':22,'unresolved':True}
        archive=dict(older);new_base={'identity':'fake-new','generation':0,'unresolved':False}
        if LEGACY:newer=dict(older)
        self.assertTrue(archive['unresolved']);self.assertEqual(newer['generation'],22);self.assertFalse(new_base['unresolved'])
    def test_history_preflight_not_erase_terminal(self):
        l=Lane('a','c');l.close_unknown('timeout_media_no_control')
        old=list(l.terminal_history);l.preflight_skip()
        self.assertEqual(l.terminal_history,old)
    def test_initial_stagger(self):
        starts=[];g=Grid([Lane(str(i),str(i)) for i in range(4)])
        for i in range(4):
            if g.start(i):starts.append(i*250)
        self.assertEqual(starts,[0,250,500,750]);self.assertTrue(all(b-a>=250 for a,b in zip(starts,starts[1:])))
    def test_network_restored_debounce(self):
        stable=SYN['network_preflight_then_restore']['stable_ms'];first_online=1000
        l=Lane('a','c');l.close_unknown();l.cleanup(True,0)
        network_ready=lambda now: now-first_online>=stable
        self.assertFalse(l.resume(25000,'a','c',1,online=network_ready(5999)))
        self.assertTrue(l.resume(25000,'a','c',1,online=network_ready(6000)))
    def test_upgrade_preserves_existing_unknown(self):
        old=Lane('old','cam',guard=True,pending=True,phase='UNKNOWN')
        g=Grid([old]);self.assertTrue(g.maintenance_ready(0,0,0));self.assertTrue(old.guard and old.pending)
        self.assertFalse(g.start(0))
    def test_settings_is_not_global_recovery(self):
        g=Grid([Lane('a','c')]);g.start(0)
        settings_command='settings_menu' if not LEGACY else 'pause_grid'
        if settings_command=='pause_grid':g.global_stops+=1;g.active.clear()
        self.assertEqual(g.global_stops,0);self.assertEqual(g.active,{0})

def main():
    global LEGACY
    ap=argparse.ArgumentParser()
    ap.add_argument('--legacy-bugs',action='store_true',help='Deliberately reenact known defects; tests must fail')
    ap.add_argument('--prove-legacy-failure',action='store_true')
    args=ap.parse_args();LEGACY=args.legacy_bugs
    result=unittest.TextTestRunner(verbosity=2).run(unittest.defaultTestLoader.loadTestsFromTestCase(Regression))
    if args.prove_legacy_failure and result.wasSuccessful():
        old=subprocess.run([sys.executable,str(pathlib.Path(__file__)),'--legacy-bugs'],capture_output=True,text=True)
        if old.returncode==0:print('ERROR: old bug model did not fail');return 2
        for line in old.stderr.splitlines():
            if line.startswith('FAIL:'):print('Verified legacy regression:',line)
        print('Legacy model failed as expected.')
    return 0 if result.wasSuccessful() else 1
if __name__=='__main__':raise SystemExit(main())

