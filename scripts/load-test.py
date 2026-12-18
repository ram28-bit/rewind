#!/usr/bin/env python3
"""Run isolated end-to-end surge tests against local PostgreSQL, never demo inventory."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--users',type=int,default=2000)
args=parser.parse_args()
if args.users<1000:parser.error('Use at least 1,000 users for the surge suite.')
root=Path(__file__).resolve().parents[1]
env=os.environ.copy()
java=Path('/Applications/Android Studio.app/Contents/jbr/Contents/Home')
if not env.get('JAVA_HOME') and (java/'bin/java').exists():env['JAVA_HOME']=str(java)
maven=shutil.which('mvn')
workspace_tools=root.parents[1]/'work'
if not maven:
    bundled=workspace_tools/'tools/apache-maven-3.9.9/bin/mvn'
    if bundled.exists():maven=str(bundled)
if not maven:sys.exit('Install Maven 3.9+ and Java 21+. See README.md.')
command=[maven,'-f',str(root/'backend/pom.xml'),'-Dtest=SurgeLoadIT,ArrivalLoadIT,AuthenticationLoadIT',f'-Dsurge.users={args.users}','test']
if (workspace_tools/'m2').exists():command.append(f'-Dmaven.repo.local={workspace_tools / "m2"}')
print('Using isolated rewind_surge database. This may take several minutes.',flush=True)
raise SystemExit(subprocess.run(command,cwd=root,env=env).returncode)
