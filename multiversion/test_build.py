import json
import unittest
import zipfile
from unittest.mock import patch
from pathlib import Path
from tempfile import TemporaryDirectory
import build


class BuildContract(unittest.TestCase):
    def test_matrix_is_release_coordinates_not_unique_minecraft_versions(self):
        nodes=build.matrix()
        self.assertEqual(nodes,json.loads((build.HERE/'targets.json').read_text('utf8'))['nodes'])
        self.assertEqual(len(nodes),6)
        self.assertEqual(len({(r['minecraft'],r['loader']) for r in nodes.values()}),len(nodes))
        self.assertEqual(nodes['neoforge-1.26.1.2']['minecraft'],'26.1.2')
        self.assertEqual(nodes['forge-1.20.1']['buildLoaderVersion'],'47.2.19')
        self.assertEqual({k for k,v in nodes.items() if v['capabilities']['sightplaneConfigEditor']},
                         {'forge-1.20.1','neoforge-1.21.1'})
    def test_source_ownership(self):
        common=build.sources(build.HERE/build.JAVA)-{build.ACCESSOR}
        self.assertGreaterEqual(len(common),7)
        for name in build.matrix():
            self.assertFalse(common & build.sources(build.ROOT/name/build.JAVA))
            self.assertIn('multiversion/sources.gradle',(build.ROOT/name/'build.gradle').read_text('utf8'))
    def test_manifest_exception_is_narrow(self):
        def jar(p,stamp,extra='1',body=b'abc',resource=True):
            with zipfile.ZipFile(p,'w') as z:
                z.writestr('Test.class',body)
                z.writestr('META-INF/MANIFEST.MF',
                           f'Manifest-Version: 1.0\r\nImplementation-Timestamp: {stamp}\r\nOther: {extra}\r\n')
                if resource:z.writestr('lang.json','{}')
        with TemporaryDirectory() as d:
            a,b=Path(d)/'a.jar',Path(d)/'b.jar'
            old,new='2026-01-01T03:00:00+0800','2026-02-03T12:34:56+0800'
            jar(a,old);jar(b,new)
            self.assertTrue(build.compare(a,b,'forge')['contentParity'])
            self.assertFalse(build.compare(a,b,'fabric')['contentParity'])
            jar(b,new,extra='2')
            self.assertFalse(build.compare(a,b,'forge')['contentParity'])
            jar(b,new,body=b'broken',resource=False)
            r=build.compare(b,a,'forge')
            self.assertFalse(r['contentParity']);self.assertEqual(r['changed'],['Test.class'])
            self.assertEqual(r['removed'],['lang.json'])
            with self.assertRaises(ValueError):build.compare(a,a,'forge')
    def test_sightplane_shadow_wiring(self):
        # The themed loaders have separate native draw calls; a shared policy test alone
        # would not catch either calling drawString(..., part.shadow()) directly again.
        for node in ("forge-1.20.1", "neoforge-1.21.1"):
            with self.subTest(node=node):
                src=(build.ROOT/node/build.JAVA/"com/bubbleanyway/client/BubbleOverlay.java").read_text("utf8")
                self.assertIn("BubbleTextFlow.drawShadow(skin != null, part.shadow())",src)
                self.assertIn("new TextRun(part, value, scale, advance, shadow)",src)
                self.assertIn("shadow || part.underlined()",src)
                self.assertIn("withAlpha(run.part().color(), alpha), run.shadow())",src)
                self.assertIn("BubbleTextFlow.drawShadow(skin != null, state.shadow())",src)
                self.assertIn("withAlpha(state.textColor(), alpha), cachedLabel.shadow())",src)
                self.assertNotIn("!painted && state.shadow()",src)

    def test_generated_scope_and_adapter_drift_fail_closed(self):
        node='fabric-1.20.1'
        with TemporaryDirectory() as tmp:
            root=Path(tmp);generator=root/'multi'
            original=generator/build.JAVA;export=generator/'versions'/node/'build/bubble-export'
            local=root/node/build.JAVA;common=Path('example/Flow.java')
            def write(path,data):
                path.parent.mkdir(parents=True,exist_ok=True);path.write_text(data,'utf8')
            for folder in (original,export):write(folder/common,'class Flow {}')
            for folder in (original,export,local):write(folder/build.ACCESSOR,'interface Toast {}')
            with patch.object(build,'HERE',generator),patch.object(build,'ROOT',root):
                self.assertEqual(build.verify_export(node),2)
                write(local/build.ACCESSOR,'interface Changed {}')
                with self.assertRaisesRegex(ValueError,'adapter differs'):build.verify_export(node)
                write(local/build.ACCESSOR,'interface Toast {}');write(local/common,'class Flow {}')
                with self.assertRaisesRegex(ValueError,'shadows'):build.verify_export(node)
                (local/common).unlink();write(export/'Extra.java','class Extra {}')
                with self.assertRaisesRegex(ValueError,'missing or extra'):build.verify_export(node)
    def test_legacy_fabric_adapter_drift_is_detectable(self):
        vs=[]
        for n in ('fabric-1.20.1','fabric-1.21.1'):
            vs.append(build.code_lines((build.ROOT/n/build.JAVA/build.ACCESSOR).read_text('utf8')))
        self.assertNotEqual(vs[0],vs[1])

if __name__=='__main__':unittest.main()
