ssh -i rsa -p 42132 root@192.168.1.157 '
  mkdir -p ~/backup &&
  if [ -f /root/investments-1.0.0.jar  ]; then
    mv /root/investments-1.0.0.jar ~/backup/investments.jar.$(date +%Y%m%d_%H%M%S)
  fi
' && scp -i rsa -P 42132 ~/Desktop/empire/backend/target/investments-1.0.0.jar root@192.168.1.157:/root &&
ssh -i rsa -p 42132 root@192.168.1.157 '
  cd /root
  sudo screen -S empire -X quit
  sudo screen -S empire -d -m bash && sleep 1 && sudo screen -S empire -p 0 -X stuff "java -jar investments-1.0.0.jar^M"
'
