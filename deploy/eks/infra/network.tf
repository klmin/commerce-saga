# VPC 하나, 가용 영역 2개에 퍼블릭·프라이빗 서브넷 하나씩.
#   퍼블릭  : 노드. 공인 IP 로 바로 나간다(NAT 게이트웨이 요금을 내지 않는다)
#   프라이빗: ALB. 인터넷으로 가는 길이 없다

resource "aws_vpc" "this" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true

  tags = { Name = var.name }
}

# CloudFront VPC 오리진도 VPC 에 인터넷 게이트웨이가 있어야 한다
resource "aws_internet_gateway" "this" {
  vpc_id = aws_vpc.this.id

  tags = { Name = var.name }
}

resource "aws_subnet" "public" {
  count = length(var.azs)

  vpc_id                  = aws_vpc.this.id
  availability_zone       = var.azs[count.index]
  cidr_block              = cidrsubnet(var.vpc_cidr, 4, count.index)
  map_public_ip_on_launch = true

  tags = { Name = "${var.name}-public-${substr(var.azs[count.index], -1, 1)}" }
}

resource "aws_subnet" "private" {
  count = length(var.azs)

  vpc_id            = aws_vpc.this.id
  availability_zone = var.azs[count.index]
  cidr_block        = cidrsubnet(var.vpc_cidr, 4, 8 + count.index)

  tags = {
    Name = "${var.name}-private-${substr(var.azs[count.index], -1, 1)}"
    # AWS Load Balancer Controller 가 이 태그로 프라이빗 ALB 자리를 찾는다
    "kubernetes.io/role/internal-elb" = "1"
  }
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.this.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.this.id
  }

  tags = { Name = "${var.name}-public" }
}

resource "aws_route_table_association" "public" {
  count = length(var.azs)

  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}
